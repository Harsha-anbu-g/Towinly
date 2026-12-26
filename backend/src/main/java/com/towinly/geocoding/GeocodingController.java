package com.towinly.geocoding;

import com.towinly.common.dto.ErrorResponse;
import com.towinly.geocoding.dto.GeoResult;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.UUID;

@RestController
@RequestMapping("/api/geocode")
@RequiredArgsConstructor
public class GeocodingController {

    /** Longer than any address. Such a text is not a place, so nobody is asked about it. */
    private static final int MAX_QUERY_LENGTH = 200;

    private final GeocodingService geocodingService;

    // Returns the best lat/lng/city for a typed place, or 404 when nothing matches.
    @GetMapping("/search")
    public ResponseEntity<GeoResult> search(Authentication auth, @RequestParam("q") String query) {
        if (query.length() > MAX_QUERY_LENGTH) return ResponseEntity.notFound().build();
        return geocodingService.forwardGeocode(UUID.fromString(auth.getName()), query)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @ExceptionHandler(PlaceSearchUnavailableException.class)
    public ResponseEntity<ErrorResponse> handleUnavailable(PlaceSearchUnavailableException ex) {
        return ResponseEntity.status(503)
                .body(new ErrorResponse(ex.getMessage(), 503, LocalDateTime.now()));
    }
}
