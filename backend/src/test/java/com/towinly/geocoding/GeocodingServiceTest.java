package com.towinly.geocoding;

import com.towinly.geocoding.dto.GeoResult;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class GeocodingServiceTest {

    private static final UUID ME = UUID.randomUUID();

    // Builds a GeocodingService whose RestClient returns `body` (or throws if null) for any GET.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private GeocodingService serviceReturning(Object body) {
        RestClient client = mock(RestClient.class);
        RestClient.RequestHeadersUriSpec uriSpec = mock(RestClient.RequestHeadersUriSpec.class);
        RestClient.RequestHeadersSpec headersSpec = mock(RestClient.RequestHeadersSpec.class);
        RestClient.ResponseSpec responseSpec = mock(RestClient.ResponseSpec.class);

        when(client.get()).thenReturn(uriSpec);
        when(uriSpec.uri(anyString(), any(Object[].class))).thenReturn(headersSpec);
        when(uriSpec.uri(anyString())).thenReturn(headersSpec);
        when(headersSpec.header(anyString(), anyString())).thenReturn(headersSpec);
        when(headersSpec.retrieve()).thenReturn(responseSpec);
        if (body == null) {
            when(responseSpec.body(any(org.springframework.core.ParameterizedTypeReference.class)))
                    .thenThrow(new RuntimeException("timeout"));
        } else {
            when(responseSpec.body(any(org.springframework.core.ParameterizedTypeReference.class)))
                    .thenReturn(body);
        }
        return new GeocodingService(client, "Towinly-Test/1.0",
                new PlaceSearchRateLimiter(), new MapCallPace(() -> 0, millis -> { }));
    }

    @Test
    void reverseGeocodeReturnsCityFromAddress() {
        Map<String, Object> body = Map.of(
                "address", Map.of("city", "Toronto", "country", "Canada"),
                "display_name", "Toronto, Ontario, Canada");
        GeocodingService svc = serviceReturning(body);

        String city = svc.reverseGeocode(ME, 43.65, -79.38);

        assertThat(city).isEqualTo("Toronto");
    }

    @Test
    void reverseGeocodeFallsBackThroughTownVillageSuburb() {
        Map<String, Object> body = Map.of(
                "address", Map.of("suburb", "Scarborough"),
                "display_name", "Scarborough, Toronto, Canada");
        GeocodingService svc = serviceReturning(body);

        assertThat(svc.reverseGeocode(ME, 43.77, -79.25)).isEqualTo("Scarborough");
    }

    @Test
    void aFailedReverseLookupIsNotAnAnswer() {
        GeocodingService svc = serviceReturning(null); // RestClient throws

        assertThatThrownBy(() -> svc.reverseGeocode(ME, 43.65, -79.38))
                .isInstanceOf(PlaceSearchUnavailableException.class);
    }

    @Test
    void aPointWithoutATownNeverGetsAHouseNumberForATown() {
        assertThat(serviceReturning(Map.of("display_name", "12, Concession Road 4, Ontario, Canada",
                "address", Map.of("house_number", "12", "road", "Concession Road 4", "state", "Ontario")))
                .reverseGeocode(ME, 48.1, -80.1)).isNull();
        assertThat(serviceReturning(Map.of("error", "Unable to geocode")).reverseGeocode(ME, 0, 0)).isNull();
    }

    @Test
    void forwardGeocodeReturnsTopHit() {
        List<Map<String, Object>> body = List.of(Map.of(
                "lat", "43.7731", "lon", "-79.2578",
                "display_name", "Scarborough, Toronto, Canada",
                "address", Map.of("suburb", "Scarborough", "city", "Toronto")));
        GeocodingService svc = serviceReturning(body);

        Optional<GeoResult> result = svc.forwardGeocode(ME, "Scarborough");

        assertThat(result).isPresent();
        assertThat(result.get().getLat()).isEqualTo(43.7731);
        assertThat(result.get().getLng()).isEqualTo(-79.2578);
        assertThat(result.get().getCity()).isEqualTo("Scarborough");
    }

    @Test
    void forwardGeocodeEmptyWhenNoMatch() {
        GeocodingService svc = serviceReturning(List.of());

        assertThat(svc.forwardGeocode(ME, "asdfghjkl")).isEmpty();
    }

    @Test
    void aFailedSearchIsNotReportedAsAPlaceThatDoesNotExist() {
        GeocodingService svc = serviceReturning(null);

        assertThatThrownBy(() -> svc.forwardGeocode(ME, "Scarborough"))
                .isInstanceOf(PlaceSearchUnavailableException.class);
    }

    @Test
    void aPlaceThatIsSearchedForKeepsItsOwnName() {
        assertThat(townFor("Scarborough, Toronto, Golden Horseshoe, Ontario, Canada",
                Map.of("suburb", "Scarborough", "city", "Toronto", "state", "Ontario", "country", "Canada")))
                .isEqualTo("Scarborough");
        assertThat(townFor("The Beaches, Old Toronto, Toronto, Ontario, Canada",
                Map.of("neighbourhood", "The Beaches", "city", "Toronto"))).isEqualTo("The Beaches");
        assertThat(townFor("Elora, Centre Wellington, Wellington County, Ontario, Canada",
                Map.of("village", "Elora", "town", "Centre Wellington", "county", "Wellington County"))).isEqualTo("Elora");
        assertThat(townFor("Montréal, Agglomération de Montréal, Québec, Canada",
                Map.of("city", "Montréal", "region", "Agglomération de Montréal"))).isEqualTo("Montréal");
        assertThat(townFor("Ontario, Canada", Map.of("state", "Ontario", "country", "Canada"))).isEqualTo("Ontario");
    }

    @Test
    void anythingMoreExactThanAnAreaIsNamedByItsTown() {
        assertThat(townFor("12, Elm Street, Westmount, Montreal, Quebec, H3Z 1A1, Canada",
                Map.of("house_number", "12", "road", "Elm Street", "suburb", "Westmount", "city", "Montreal")))
                .isEqualTo("Montreal");
        assertThat(townFor("Elm Street, Oakville, Ontario, L6J 1A1, Canada",
                Map.of("road", "Elm Street", "town", "Oakville"))).isEqualTo("Oakville");
        assertThat(townFor("SW1A 1AA, Westminster, London, England, United Kingdom",
                Map.of("postcode", "SW1A 1AA", "suburb", "Westminster", "city", "London"))).isEqualTo("London");
        assertThat(townFor("Sunrise Care Home, 8, Lake Road, Ajax, Ontario, Canada",
                Map.of("amenity", "Sunrise Care Home", "house_number", "8", "road", "Lake Road", "town", "Ajax"))).isEqualTo("Ajax");
        assertThat(townFor("40, Range Road 12, Alberta, Canada",
                Map.of("house_number", "40", "road", "Range Road 12", "state", "Alberta", "country", "Canada"))).isEqualTo("Alberta");
        assertThat(townFor("12, Elm Street", Map.of())).isNull();
    }

    private String townFor(String displayName, Map<String, String> address) {
        return serviceReturning(List.of(Map.of("lat", "45.5", "lon", "-73.6",
                "display_name", displayName, "address", address)))
                .forwardGeocode(ME, "anything").orElseThrow().getCity();
    }

    @Test
    void forwardGeocodeBlankQueryReturnsEmpty() {
        GeocodingService svc = serviceReturning(List.of());

        assertThat(svc.forwardGeocode(ME, "   ")).isEmpty();
    }

    // A Canadian postcode — even lowercase with no space — must resolve via the
    // Zippopotam FSA lookup (/ca/H3H), since Nominatim can't geocode them at all.
    @Test
    void forwardGeocodeResolvesCompactCanadianPostcodeViaZippopotam() {
        Map<String, Object> body = Map.of(
                "post code", "H3H",
                "places", List.of(Map.of(
                        "place name", "Downtown Montreal South & West",
                        "latitude", "45.5123", "longitude", "-73.5967")));
        UriCapturingService svc = UriCapturingService.returning(body);

        Optional<GeoResult> result = svc.service.forwardGeocode(ME, "h3h1h4");

        assertThat(result).isPresent();
        assertThat(result.get().getLat()).isEqualTo(45.5123);
        assertThat(result.get().getLng()).isEqualTo(-73.5967);
        assertThat(result.get().getCity()).isEqualTo("Downtown Montreal South & West");
        verify(svc.uriSpec).uri("/ca/H3H");
    }

    // A bare US zip must use the Zippopotam lookup instead of the free-form
    // search, which matches numeric postcodes anywhere in the world.
    @Test
    void forwardGeocodeResolvesUsZipViaZippopotam() {
        Map<String, Object> body = Map.of(
                "post code", "10001",
                "places", List.of(Map.of(
                        "place name", "New York City",
                        "latitude", "40.7484", "longitude", "-73.9967")));
        UriCapturingService svc = UriCapturingService.returning(body);

        Optional<GeoResult> result = svc.service.forwardGeocode(ME, "10001");

        assertThat(result).isPresent();
        assertThat(result.get().getCity()).isEqualTo("New York City");
        verify(svc.uriSpec).uri("/us/10001");
    }

    // When the postcode company does not know the code (a 404), fall back
    // to the free-form Nominatim search so town-like queries still resolve.
    @Test
    @SuppressWarnings("unchecked")
    void forwardGeocodeFallsBackToFreeFormWhenThePostcodeIsUnknown() {
        UriCapturingService svc = UriCapturingService.returning(null);
        when(svc.responseSpec.body(any(org.springframework.core.ParameterizedTypeReference.class)))
                .thenThrow(unknown())
                .thenReturn(List.of(Map.of(
                        "lat", "40.7484", "lon", "-73.9967",
                        "display_name", "Manhattan, New York, United States",
                        "address", Map.of("suburb", "Manhattan", "city", "New York"))));

        Optional<GeoResult> result = svc.service.forwardGeocode(ME, "10001");

        assertThat(result).isPresent();
        assertThat(result.get().getCity()).isEqualTo("Manhattan");
        verify(svc.uriSpec).uri(contains("q={q}"), any(Object[].class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void aPostcodeIsNotGuessedWhileThePostcodeCompanyIsDown() {
        UriCapturingService svc = UriCapturingService.returning(null);
        when(svc.responseSpec.body(any(org.springframework.core.ParameterizedTypeReference.class)))
                .thenThrow(new RuntimeException("timeout"));

        assertThatThrownBy(() -> svc.service.forwardGeocode(ME, "10001"))
                .isInstanceOf(PlaceSearchUnavailableException.class);
        verify(svc.uriSpec, never()).uri(contains("q={q}"), any(Object[].class));
    }

    private static HttpClientErrorException unknown() {
        return HttpClientErrorException.create(org.springframework.http.HttpStatus.NOT_FOUND, "Not Found",
                org.springframework.http.HttpHeaders.EMPTY, new byte[0], null);
    }

    // Town names must skip the postcode lookup and go straight to free-form search.
    @Test
    void forwardGeocodeTownNameStaysFreeForm() {
        List<Map<String, Object>> body = List.of(Map.of(
                "lat", "43.7731", "lon", "-79.2578",
                "display_name", "Scarborough, Toronto, Canada",
                "address", Map.of("suburb", "Scarborough", "city", "Toronto")));
        UriCapturingService svc = UriCapturingService.returning(body);

        assertThat(svc.service.forwardGeocode(ME, "Scarborough")).isPresent();
        verify(svc.uriSpec, never()).uri(anyString());
    }

    // Mock harness that keeps the uriSpec/responseSpec visible for verification.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static class UriCapturingService {
        final GeocodingService service;
        final RestClient.RequestHeadersUriSpec uriSpec;
        final RestClient.ResponseSpec responseSpec;

        private UriCapturingService(GeocodingService service,
                                    RestClient.RequestHeadersUriSpec uriSpec,
                                    RestClient.ResponseSpec responseSpec) {
            this.service = service;
            this.uriSpec = uriSpec;
            this.responseSpec = responseSpec;
        }

        static UriCapturingService returning(Object body) {
            RestClient client = mock(RestClient.class);
            RestClient.RequestHeadersUriSpec uriSpec = mock(RestClient.RequestHeadersUriSpec.class);
            RestClient.RequestHeadersSpec headersSpec = mock(RestClient.RequestHeadersSpec.class);
            RestClient.ResponseSpec responseSpec = mock(RestClient.ResponseSpec.class);
            when(client.get()).thenReturn(uriSpec);
            when(uriSpec.uri(anyString(), any(Object[].class))).thenReturn(headersSpec);
            when(uriSpec.uri(anyString())).thenReturn(headersSpec);
            when(headersSpec.header(anyString(), anyString())).thenReturn(headersSpec);
            when(headersSpec.retrieve()).thenReturn(responseSpec);
            if (body != null) {
                when(responseSpec.body(any(org.springframework.core.ParameterizedTypeReference.class)))
                        .thenReturn(body);
            }
            return new UriCapturingService(new GeocodingService(client, "Towinly-Test/1.0",
                new PlaceSearchRateLimiter(), new MapCallPace(() -> 0, millis -> { })), uriSpec, responseSpec);
        }
    }
}
