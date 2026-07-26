package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.response.DeleteStorageAssetsResponse;
import com.java.bukae.project.dto.response.StorageAssetListResponse;
import com.java.bukae.project.dto.response.StorageAssetResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
public class ProjectStorageAssetService {

    private static final int STORAGE_LIST_PAGE_SIZE = 100;
    private static final int STORAGE_DELETE_BATCH_SIZE = 100;

    private final ProjectRetentionGuard projectRetentionGuard;
    private final RestTemplate restTemplate;

    @Value("${app.supabase.url:}")
    private String supabaseUrl;

    @Value("${app.supabase.service-key:}")
    private String supabaseServiceKey;

    @Value("${app.supabase.storage-bucket:bukae-project-artifacts}")
    private String bucket;

    @Value("${app.supabase.signed-url-ttl-seconds:900}")
    private int signedUrlTtlSeconds;

    @Autowired
    public ProjectStorageAssetService(
            RestTemplate restTemplate,
            ProjectRetentionGuard projectRetentionGuard
    ) {
        this.restTemplate = restTemplate;
        this.projectRetentionGuard = projectRetentionGuard;
    }

    public StorageAssetListResponse listBucketAssets(UUID projectId, UUID userId) {
        ensureOwnedProject(projectId, userId);

        if (!isConfigured()) {
            return new StorageAssetListResponse(projectId, false, bucket, projectPrefix(userId, projectId), List.of());
        }

        String sourcePrefix = projectPrefix(userId, projectId);
        Map<String, StorageAssetResponse> assetsByPath = new LinkedHashMap<>();
        listAllAssetsInBucket(sourcePrefix).forEach(asset -> assetsByPath.put(asset.path(), asset));

        return new StorageAssetListResponse(
                projectId,
                true,
                bucket,
                sourcePrefix,
                assetsByPath.values().stream()
                        .sorted(Comparator.comparing(StorageAssetResponse::path))
                        .toList()
        );
    }

    public DeleteStorageAssetsResponse deleteBucketAssets(UUID projectId, UUID userId, List<String> rawPaths) {
        ensureOwnedProject(projectId, userId);

        if (!isConfigured()) {
            throw new BusinessException(ErrorCode.SERVER_CONFIG_ERROR, "Supabase Storage 설정이 없어 삭제할 수 없습니다.");
        }

        String sourcePrefix = projectPrefix(userId, projectId);
        List<String> paths = normalizeRequestedPaths(rawPaths, sourcePrefix);
        if (paths.isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "삭제할 storage path를 선택해야 합니다.");
        }

        List<StorageAssetResponse> deletedAssets = deletePaths(paths);
        return new DeleteStorageAssetsResponse(projectId, bucket, paths, paths.size(), deletedAssets);
    }

    /**
     * Deletes only the two server-owned project prefixes.  Cleanup callers never
     * provide an arbitrary Storage path.
     */
    public void deleteCanonicalProjectAssets(UUID userId, UUID projectId) {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(projectId, "projectId");
        if (!isConfigured()) {
            throw new BusinessException(ErrorCode.SERVER_CONFIG_ERROR, "Supabase Storage 설정이 없어 삭제할 수 없습니다.");
        }
        List<String> prefixes = List.of(
                "users/" + userId + "/projects/" + projectId,
                "projects/" + projectId
        );
        for (String prefix : prefixes) {
            List<String> paths = listAllObjectPathsInBucket(prefix);
            for (int offset = 0; offset < paths.size(); offset += STORAGE_DELETE_BATCH_SIZE) {
                deletePaths(paths.subList(offset, Math.min(offset + STORAGE_DELETE_BATCH_SIZE, paths.size())));
            }
        }
    }

    public void deleteProjectAssets(UUID userId, UUID projectId) {
        deleteCanonicalProjectAssets(userId, projectId);
    }

    public String createSignedAssetUrl(String rawPath) {
        if (!isConfigured()) {
            return "";
        }
        String path = normalizeObjectPath("", rawPath);
        if (!StringUtils.hasText(path)) {
            return "";
        }
        return signedUrl(path);
    }

    public String createSignedProjectAssetUrl(UUID userId, UUID projectId, String rawPath) {
        String path = normalizeObjectPath("", rawPath);
        if (!isPathUnderPrefix(path, projectPrefix(userId, projectId))) {
            return "";
        }
        return createSignedAssetUrl(path);
    }

    public boolean isProjectScopedObjectPresent(UUID userId, UUID projectId, String rawPath) {
        if (!isConfigured()) {
            return false;
        }
        String path = normalizeObjectPath("", rawPath);
        String projectPrefix = projectPrefix(userId, projectId);
        if (!isPathUnderPrefix(path, projectPrefix) || path.equals(projectPrefix)) {
            return false;
        }
        int separator = path.lastIndexOf('/');
        String parentPrefix = separator > 0 ? path.substring(0, separator) : projectPrefix;
        String expectedPath = path;
        int offset = 0;
        while (true) {
            List<Map<String, Object>> objects = listObjects(parentPrefix, STORAGE_LIST_PAGE_SIZE, offset);
            for (Map<String, Object> object : objects) {
                String candidatePath = normalizeObjectPath(parentPrefix, stringValue(object.get("name")));
                if (expectedPath.equals(candidatePath) && !isFolderObject(object)) {
                    return true;
                }
            }
            if (objects.size() < STORAGE_LIST_PAGE_SIZE) {
                return false;
            }
            offset += STORAGE_LIST_PAGE_SIZE;
        }
    }

    private void ensureOwnedProject(UUID projectId, UUID userId) {
        projectRetentionGuard.requireOwnedAndAccessible(projectId, userId);
    }

    private String projectPrefix(UUID userId, UUID projectId) {
        return "users/" + userId + "/projects/" + projectId;
    }

    private List<StorageAssetResponse> listAllAssetsInBucket(String sourcePrefix) {
        Map<String, StorageAssetResponse> assetsByPath = new LinkedHashMap<>();
        ArrayDeque<String> prefixes = new ArrayDeque<>();
        Set<String> visitedPrefixes = new LinkedHashSet<>();

        prefixes.add(sourcePrefix);
        visitedPrefixes.add(sourcePrefix);

        while (!prefixes.isEmpty()) {
            String prefix = prefixes.removeFirst();
            int offset = 0;

            while (true) {
                List<Map<String, Object>> objects = listObjects(prefix, STORAGE_LIST_PAGE_SIZE, offset);
                for (Map<String, Object> object : objects) {
                    String name = stringValue(object.get("name")).trim();
                    if (!StringUtils.hasText(name)) {
                        continue;
                    }

                    String path = normalizeObjectPath(prefix, name);
                    if (isFolderObject(object)) {
                        if (StringUtils.hasText(path) && visitedPrefixes.add(path)) {
                            prefixes.addLast(path);
                        }
                        continue;
                    }

                    StorageAssetResponse asset = toAsset(prefix, object);
                    if (asset != null) {
                        assetsByPath.put(asset.path(), asset);
                    }
                }

                if (objects.size() < STORAGE_LIST_PAGE_SIZE) {
                    break;
                }
                offset += STORAGE_LIST_PAGE_SIZE;
            }
        }

        return new ArrayList<>(assetsByPath.values());
    }

    private List<String> listAllObjectPathsInBucket(String sourcePrefix) {
        Map<String, String> paths = new LinkedHashMap<>();
        ArrayDeque<String> prefixes = new ArrayDeque<>();
        Set<String> visitedPrefixes = new LinkedHashSet<>();
        prefixes.add(sourcePrefix);
        visitedPrefixes.add(sourcePrefix);

        while (!prefixes.isEmpty()) {
            String prefix = prefixes.removeFirst();
            int offset = 0;
            while (true) {
                List<Map<String, Object>> objects = listObjects(prefix, STORAGE_LIST_PAGE_SIZE, offset);
                for (Map<String, Object> object : objects) {
                    String name = stringValue(object.get("name")).trim();
                    if (!StringUtils.hasText(name)) {
                        continue;
                    }
                    String path = normalizeObjectPath(prefix, name);
                    if (isFolderObject(object)) {
                        if (StringUtils.hasText(path) && visitedPrefixes.add(path)) {
                            prefixes.addLast(path);
                        }
                    } else if (StringUtils.hasText(path)) {
                        paths.put(path, path);
                    }
                }
                if (objects.size() < STORAGE_LIST_PAGE_SIZE) {
                    break;
                }
                offset += STORAGE_LIST_PAGE_SIZE;
            }
        }
        return new ArrayList<>(paths.values());
    }

    private boolean isConfigured() {
        return StringUtils.hasText(supabaseUrl) && StringUtils.hasText(supabaseServiceKey) && StringUtils.hasText(bucket);
    }

    private List<Map<String, Object>> listObjects(String prefix, int limit, int offset) {
        try {
            Map<String, Object> body = Map.of(
                    "prefix", prefix,
                    "limit", limit,
                    "offset", offset,
                    "sortBy", Map.of("column", "name", "order", "asc")
            );

            ResponseEntity<List<Map<String, Object>>> response = restTemplate.exchange(
                    storageApiUrl("/object/list/" + encodePathSegment(bucket)),
                    HttpMethod.POST,
                    new HttpEntity<>(body, storageHeaders()),
                    new ParameterizedTypeReference<>() {
                    }
            );

            return response.getBody() != null ? response.getBody() : List.of();
        } catch (HttpClientErrorException.NotFound missing) {
            log.info("Supabase asset prefix is already absent. prefix={}", prefix);
            return List.of();
        } catch (RestClientException error) {
            log.warn("Supabase asset list failed. prefix={}", prefix, error);
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "Supabase Storage asset 목록을 불러오지 못했습니다.");
        }
    }

    private List<StorageAssetResponse> deletePaths(List<String> paths) {
        try {
            ResponseEntity<List<Map<String, Object>>> response = restTemplate.exchange(
                    storageApiUrl("/object/" + encodePathSegment(bucket)),
                    HttpMethod.DELETE,
                    new HttpEntity<>(Map.of("prefixes", paths), storageHeaders()),
                    new ParameterizedTypeReference<>() {
                    }
            );

            List<Map<String, Object>> objects = response.getBody() != null ? response.getBody() : List.of();
            return objects.stream()
                    .map(object -> toAsset("", object))
                    .filter(Objects::nonNull)
                    .toList();
        } catch (HttpClientErrorException.NotFound missing) {
            log.info("Supabase assets are already absent. paths={}", paths);
            return List.of();
        } catch (RestClientException error) {
            log.warn("Supabase asset delete failed. paths={}", paths, error);
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "Supabase Storage asset 삭제에 실패했습니다.");
        }
    }

    private StorageAssetResponse toAsset(String prefix, Map<String, Object> object) {
        String name = stringValue(object.get("name"));
        if (!StringUtils.hasText(name)) {
            return null;
        }
        if (isFolderObject(object)) {
            return null;
        }
        String path = normalizeObjectPath(prefix, name);
        if (!StringUtils.hasText(path)) {
            return null;
        }

        Map<String, Object> metadata = object.get("metadata") instanceof Map<?, ?> rawMetadata
                ? castStringObjectMap(rawMetadata)
                : Map.of();

        return new StorageAssetResponse(
                stringValue(object.getOrDefault("bucket_id", bucket)),
                path,
                fileName(path),
                assetType(path),
                publicUrl(path),
                longValue(metadata.get("size")),
                stringValue(metadata.get("mimetype")),
                stringValue(object.get("created_at")),
                stringValue(object.get("updated_at")),
                stringValue(object.get("last_accessed_at"))
        );
    }

    private boolean isFolderObject(Map<String, Object> object) {
        Map<String, Object> metadata = object.get("metadata") instanceof Map<?, ?> rawMetadata
                ? castStringObjectMap(rawMetadata)
                : Map.of();
        if (longValue(metadata.get("size")) != null) {
            return false;
        }
        if (StringUtils.hasText(stringValue(metadata.get("mimetype")))) {
            return false;
        }
        return !StringUtils.hasText(stringValue(object.get("id")));
    }

    private List<String> normalizeRequestedPaths(List<String> rawPaths, String sourcePrefix) {
        Set<String> normalized = new LinkedHashSet<>();
        for (String rawPath : rawPaths) {
            String path = normalizeObjectPath(sourcePrefix, rawPath);
            if (StringUtils.hasText(path) && isPathUnderPrefix(path, sourcePrefix)) {
                normalized.add(path);
            }
        }
        return new ArrayList<>(normalized);
    }

    private boolean isPathUnderPrefix(String path, String sourcePrefix) {
        return path.equals(sourcePrefix) || path.startsWith(sourcePrefix + "/");
    }

    private String normalizeObjectPath(String prefix, String rawPath) {
        String path = stringValue(rawPath).trim();
        if (!StringUtils.hasText(path)) {
            return "";
        }
        path = path.replace('\\', '/');
        while (path.startsWith("/")) {
            path = path.substring(1);
        }
        if (path.contains("..")) {
            return "";
        }
        if (StringUtils.hasText(prefix) && !path.startsWith(prefix + "/") && !path.equals(prefix)) {
            path = prefix + "/" + path;
        }
        return path;
    }

    private HttpHeaders storageHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        headers.set("apikey", supabaseServiceKey);
        headers.setBearerAuth(supabaseServiceKey);
        return headers;
    }

    private String storageApiUrl(String path) {
        return stripTrailingSlash(supabaseUrl) + "/storage/v1" + path;
    }

    private String publicUrl(String path) {
        return signedUrl(path);
    }

    private String signedUrl(String path) {
        try {
            ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
                    storageApiUrl("/object/sign/" + encodePathSegment(bucket) + "/" + UriUtils.encodePath(path, StandardCharsets.UTF_8)),
                    HttpMethod.POST,
                    new HttpEntity<>(Map.of("expiresIn", Math.max(60, signedUrlTtlSeconds)), storageHeaders()),
                    new ParameterizedTypeReference<>() {
                    }
            );
            Map<String, Object> body = response.getBody() != null ? response.getBody() : Map.of();
            String signedUrl = stringValue(body.get("signedURL"));
            if (!StringUtils.hasText(signedUrl)) {
                signedUrl = stringValue(body.get("signedUrl"));
            }
            if (!StringUtils.hasText(signedUrl)) {
                return "";
            }
            if (signedUrl.startsWith("http://") || signedUrl.startsWith("https://")) {
                return signedUrl;
            }
            return stripTrailingSlash(supabaseUrl) + "/storage/v1" + signedUrl;
        } catch (RestClientException error) {
            log.warn("Supabase signed URL creation failed. path={}", path, error);
            return "";
        }
    }

    private static String stripTrailingSlash(String value) {
        String result = value != null ? value.trim() : "";
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    private static String encodePathSegment(String value) {
        return UriUtils.encodePathSegment(value, StandardCharsets.UTF_8);
    }

    private static String fileName(String path) {
        int index = path.lastIndexOf('/');
        return index >= 0 ? path.substring(index + 1) : path;
    }

    private static String assetType(String path) {
        if (path.contains("/scene_captures/")) {
            return "scene_capture";
        }
        if (path.matches(".*/thumbnail\\.[A-Za-z0-9]+$")) {
            return "thumbnail";
        }
        if (path.endsWith("/source_video.mp4")) {
            return "source_video";
        }
        if (path.endsWith("/source_metadata.json")) {
            return "source_metadata";
        }
        return "source_asset";
    }

    private static String stringValue(Object value) {
        return value != null ? String.valueOf(value) : "";
    }

    private static Long longValue(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && StringUtils.hasText(text)) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static Map<String, Object> castStringObjectMap(Map<?, ?> raw) {
        Map<String, Object> result = new LinkedHashMap<>();
        raw.forEach((key, value) -> result.put(String.valueOf(key).toLowerCase(Locale.ROOT), value));
        return result;
    }
}
