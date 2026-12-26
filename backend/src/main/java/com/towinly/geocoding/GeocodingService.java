package com.towinly.geocoding;

import com.towinly.geocoding.dto.GeoResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Turns coordinates into place names (reverse) and typed addresses into
 * coordinates (forward) using the public Nominatim/OpenStreetMap API, with
 * Zippopotam.us handling postal codes (see postcodeLookup for why).
 *
 * Nominatim's usage policy REQUIRES a descriptive User-Agent and a low request
 * rate, so all calls go through the backend (never the browser), wait their turn
 * (MapCallPace) and are cached. A place that does not exist is null/empty and is
 * remembered. A failure throws PlaceSearchUnavailableException, so it is not. What
 * people typed never reaches the log: it can be a home address.
 */
@Slf4j
@Service
public class GeocodingService {

    // Canadian postcode (H3H 1H4, h3h1h4, M1B) or a US zip (10001, 90210-1234),
    // matched after stripping spaces and uppercasing.
    private static final Pattern CA_POSTCODE = Pattern.compile("[A-Z]\\d[A-Z](\\d[A-Z]\\d)?");
    private static final Pattern US_ZIP = Pattern.compile("\\d{5}(-\\d{4})?");

    private static final List<String> TOWN_KEYS =
            List.of("city", "town", "village", "suburb", "hamlet", "municipality", "county");
    private static final List<String> WIDE_KEYS = List.of("state", "country");
    /** The parts of an address that name an area. The others name a building, a street or a postcode. */
    private static final List<String> AREA_KEYS = List.of(
            "neighbourhood", "quarter", "suburb", "borough", "district", "subdistrict", "city_district",
            "locality", "hamlet", "village", "town", "city", "municipality", "island", "county",
            "state_district", "region", "province", "state", "country");

    private final RestClient client;
    private final RestClient postcodeClient;
    private final String userAgent;
    private final PlaceSearchRateLimiter rateLimiter;
    private final MapCallPace mapCallPace;

    // Spring constructor: builds RestClients with short timeouts so a slow
    // geocoder never holds up a user's location save. @Autowired disambiguates
    // it from the package-private test constructor below.
    @Autowired
    public GeocodingService(
            @Value("${nominatim.base-url:https://nominatim.openstreetmap.org}") String baseUrl,
            @Value("${nominatim.user-agent:Towinly/1.0 (agharsha.anbu@gmail.com)}") String userAgent,
            @Value("${zippopotam.base-url:https://api.zippopotam.us}") String zippopotamBaseUrl,
            PlaceSearchRateLimiter rateLimiter,
            MapCallPace mapCallPace) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000);
        factory.setReadTimeout(3000);
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
        this.postcodeClient = RestClient.builder().baseUrl(zippopotamBaseUrl).requestFactory(factory).build();
        this.userAgent = userAgent;
        this.rateLimiter = rateLimiter;
        this.mapCallPace = mapCallPace;
    }

    // Test constructor: inject a mock RestClient (shared by both geocoders).
    GeocodingService(RestClient client, String userAgent,
                     PlaceSearchRateLimiter rateLimiter, MapCallPace mapCallPace) {
        this.client = client;
        this.postcodeClient = client;
        this.userAgent = userAgent;
        this.rateLimiter = rateLimiter;
        this.mapCallPace = mapCallPace;
    }

    @Cacheable(value = "geocode-reverse", key = "T(java.lang.Math).round(#lat*1000)+'-'+T(java.lang.Math).round(#lng*1000)")
    public String reverseGeocode(UUID userId, double lat, double lng) {
        rateLimiter.checkPosition(userId);
        mapCallPace.waitForTurn();
        try {
            Map<String, Object> body = client.get()
                    .uri("/reverse?format=jsonv2&lat={lat}&lon={lng}", lat, lng)
                    .header("User-Agent", userAgent)
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {});
            return firstNamed(body, TOWN_KEYS);
        } catch (Exception e) {
            log.warn("Reverse geocode failed: {}", e.getClass().getSimpleName());
            throw new PlaceSearchUnavailableException();
        }
    }

    @Cacheable(value = "geocode-forward", key = "#query == null ? '' : #query.trim().toLowerCase()")
    public Optional<GeoResult> forwardGeocode(UUID userId, String query) {
        if (query == null || query.isBlank()) return Optional.empty();
        rateLimiter.checkSearch(userId);
        String q = query.trim();
        Optional<GeoResult> postcodeHit = postcodeLookup(q);
        if (postcodeHit.isPresent()) return postcodeHit;
        mapCallPace.waitForTurn();
        try {
            List<Map<String, Object>> hits = client.get()
                    .uri("/search?format=jsonv2&addressdetails=1&limit=1&q={q}", q)
                    .header("User-Agent", userAgent)
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<Map<String, Object>>>() {});
            if (hits == null || hits.isEmpty()) return Optional.empty();
            Map<String, Object> top = hits.get(0);
            double lat = Double.parseDouble(top.get("lat").toString());
            double lng = Double.parseDouble(top.get("lon").toString());
            return Optional.of(new GeoResult(lat, lng, placeName(top)));
        } catch (Exception e) {
            log.warn("Forward geocode failed: {}", e.getClass().getSimpleName());
            throw new PlaceSearchUnavailableException();
        }
    }

    /**
     * Postal codes need a dedicated geocoder: OSM barely maps full Canadian
     * postcodes (so Nominatim 404s on "H3H 1H4" in any spelling), and a bare
     * numeric zip like "10001" exists in dozens of countries, so free-form
     * search returns whichever ranks first worldwide — often the wrong
     * continent. Zippopotam.us resolves US zips directly and Canadian codes at
     * the forward-sortation-area level (first 3 characters — neighbourhood
     * accuracy, which is all any free geocoder has for Canada). Anything it
     * does not know falls through to the normal Nominatim search.
     */
    private Optional<GeoResult> postcodeLookup(String query) {
        String compact = query.replaceAll("\\s+", "").toUpperCase();
        String path;
        if (CA_POSTCODE.matcher(compact).matches()) {
            path = "/ca/" + compact.substring(0, 3);
        } else if (US_ZIP.matcher(compact).matches()) {
            path = "/us/" + compact.substring(0, 5);
        } else {
            return Optional.empty();
        }
        try {
            Map<String, Object> body = postcodeClient.get()
                    .uri(path)
                    .header("User-Agent", userAgent)
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {});
            if (body == null || !(body.get("places") instanceof List<?> places) || places.isEmpty()) {
                return Optional.empty();
            }
            if (!(places.get(0) instanceof Map<?, ?> place)) return Optional.empty();
            double lat = Double.parseDouble(place.get("latitude").toString());
            double lng = Double.parseDouble(place.get("longitude").toString());
            Object name = place.get("place name");
            return Optional.of(new GeoResult(lat, lng, name == null ? null : name.toString()));
        } catch (HttpClientErrorException.NotFound unknownPostcode) {
            return Optional.empty();
        } catch (Exception e) {
            log.warn("Postcode lookup failed: {}", e.getClass().getSimpleName());
            throw new PlaceSearchUnavailableException();
        }
    }

    /** An area keeps its own name. Anything more exact, such as a street address, is named by its town. */
    private static String placeName(Map<String, Object> hit) {
        String display = String.valueOf(hit.get("display_name"));
        if (hit.get("address") instanceof Map<?, ?> address) {
            for (String key : AREA_KEYS) {
                Object name = address.get(key);
                if (name != null && (display.equals(name) || display.startsWith(name + ","))) return name.toString();
            }
        }
        String town = firstNamed(hit, TOWN_KEYS);
        return town != null ? town : firstNamed(hit, WIDE_KEYS);
    }

    private static String firstNamed(Map<String, Object> body, List<String> keys) {
        if (body == null || !(body.get("address") instanceof Map<?, ?> address)) return null;
        for (String key : keys) {
            Object name = address.get(key);
            if (name != null) return name.toString();
        }
        return null;
    }
}
