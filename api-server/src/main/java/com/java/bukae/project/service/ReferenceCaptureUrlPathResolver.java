package com.java.bukae.project.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriUtils;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public final class ReferenceCaptureUrlPathResolver {

    private static final String SIGNED_OBJECT_ROUTE_PREFIX = "/storage/v1/object/sign/";
    private static final Pattern PERCENT_ESCAPE = Pattern.compile("%[0-9a-fA-F]{2}");

    private final URI configuredOrigin;
    private final String configuredBucket;

    public ReferenceCaptureUrlPathResolver(
            @Value("${app.supabase.url:}") String supabaseUrl,
            @Value("${app.supabase.storage-bucket:bukae-project-artifacts}") String storageBucket
    ) {
        this.configuredOrigin = parseConfiguredOrigin(supabaseUrl);
        this.configuredBucket = normalizeBucket(storageBucket);
    }

    public Optional<String> resolve(
            String rawSignedUrl,
            UUID expectedProjectId,
            UUID expectedGenerationRequestId
    ) {
        if (configuredOrigin == null
                || !StringUtils.hasText(configuredBucket)
                || !StringUtils.hasText(rawSignedUrl)
                || expectedProjectId == null
                || expectedGenerationRequestId == null) {
            return Optional.empty();
        }

        URI candidate;
        try {
            candidate = new URI(rawSignedUrl.trim());
        } catch (URISyntaxException | IllegalArgumentException ignored) {
            return Optional.empty();
        }

        if (!isSameOrigin(candidate)
                || candidate.getUserInfo() != null
                || candidate.getRawFragment() != null) {
            return Optional.empty();
        }

        String rawPath = candidate.getRawPath();
        if (!StringUtils.hasText(rawPath) || !rawPath.startsWith(SIGNED_OBJECT_ROUTE_PREFIX)) {
            return Optional.empty();
        }

        String bucketAndObject = rawPath.substring(SIGNED_OBJECT_ROUTE_PREFIX.length());
        int separator = bucketAndObject.indexOf('/');
        if (separator <= 0 || separator == bucketAndObject.length() - 1) {
            return Optional.empty();
        }

        Optional<String> bucket = decodeOnce(bucketAndObject.substring(0, separator));
        Optional<String> objectPath = decodeOnce(bucketAndObject.substring(separator + 1));
        if (bucket.isEmpty() || objectPath.isEmpty() || !configuredBucket.equals(bucket.get())) {
            return Optional.empty();
        }

        return isExpectedObjectPath(objectPath.get(), expectedProjectId, expectedGenerationRequestId)
                ? objectPath
                : Optional.empty();
    }

    public boolean isExpectedObjectPath(
            String objectPath,
            UUID expectedProjectId,
            UUID expectedGenerationRequestId
    ) {
        if (!StringUtils.hasText(objectPath)
                || expectedProjectId == null
                || expectedGenerationRequestId == null
                || objectPath.startsWith("/")
                || objectPath.contains("\\")
                || PERCENT_ESCAPE.matcher(objectPath).find()) {
            return false;
        }

        String expectedPrefix = "projects/" + expectedProjectId
                + "/generations/" + expectedGenerationRequestId
                + "/reference-captures/";
        if (!objectPath.startsWith(expectedPrefix)) {
            return false;
        }

        String[] segments = objectPath.split("/", -1);
        String[] prefixSegments = expectedPrefix.substring(0, expectedPrefix.length() - 1).split("/", -1);
        if (segments.length != prefixSegments.length + 1) {
            return false;
        }

        for (int index = 0; index < prefixSegments.length; index++) {
            if (!prefixSegments[index].equals(segments[index])) {
                return false;
            }
        }

        for (String segment : segments) {
            if (!StringUtils.hasText(segment) || ".".equals(segment) || "..".equals(segment)) {
                return false;
            }
        }
        return true;
    }

    private boolean isSameOrigin(URI candidate) {
        if (candidate.getScheme() == null
                || candidate.getHost() == null
                || !configuredOrigin.getScheme().equalsIgnoreCase(candidate.getScheme())
                || !configuredOrigin.getHost().equalsIgnoreCase(candidate.getHost())) {
            return false;
        }
        return effectivePort(configuredOrigin) == effectivePort(candidate);
    }

    private Optional<String> decodeOnce(String value) {
        if (!StringUtils.hasText(value)) {
            return Optional.empty();
        }
        try {
            String decoded = UriUtils.decode(value, StandardCharsets.UTF_8);
            if (!StringUtils.hasText(decoded) || PERCENT_ESCAPE.matcher(decoded).find()) {
                return Optional.empty();
            }
            return Optional.of(decoded);
        } catch (IllegalArgumentException ignored) {
            return Optional.empty();
        }
    }

    private URI parseConfiguredOrigin(String rawSupabaseUrl) {
        if (!StringUtils.hasText(rawSupabaseUrl)) {
            return null;
        }
        try {
            URI parsed = new URI(rawSupabaseUrl.trim());
            String path = parsed.getPath();
            if (parsed.getScheme() == null
                    || parsed.getHost() == null
                    || parsed.getUserInfo() != null
                    || parsed.getRawQuery() != null
                    || parsed.getRawFragment() != null
                    || (path != null && !path.isEmpty() && !"/".equals(path))) {
                return null;
            }
            return parsed;
        } catch (URISyntaxException | IllegalArgumentException ignored) {
            return null;
        }
    }

    private String normalizeBucket(String rawBucket) {
        String bucket = rawBucket != null ? rawBucket.trim() : "";
        if (!StringUtils.hasText(bucket) || bucket.contains("/") || bucket.contains("\\") || bucket.contains("%")) {
            return "";
        }
        return bucket;
    }

    private int effectivePort(URI uri) {
        if (uri.getPort() >= 0) {
            return uri.getPort();
        }
        String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
        return switch (scheme) {
            case "https" -> 443;
            case "http" -> 80;
            default -> -1;
        };
    }
}
