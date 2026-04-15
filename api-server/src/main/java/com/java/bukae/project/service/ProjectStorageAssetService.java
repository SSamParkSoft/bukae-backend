package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.response.DeleteStorageAssetsResponse;
import com.java.bukae.project.dto.response.StorageAssetListResponse;
import com.java.bukae.project.dto.response.StorageAssetResponse;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.ProjectRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Slf4j
@Service
public class ProjectStorageAssetService {

    private static final Pattern SAFE_BENCHMARK_SOURCE_PATH = Pattern.compile(
            "^sources/[A-Za-z0-9._-]+/(source_video\\.mp4|thumbnail\\.jpg|source_metadata\\.json|scene_captures/scene_\\d{3}\\.jpg)$"
    );

    private final ProjectRepository projectRepository;
    private final BenchmarkAnalysisRepository benchmarkAnalysisRepository;
    private final RestTemplate restTemplate;

    @Value("${app.supabase.url:}")
    private String supabaseUrl;

    @Value("${app.supabase.service-key:}")
    private String supabaseServiceKey;

    @Value("${app.supabase.storage-bucket:videos}")
    private String bucket;

    public ProjectStorageAssetService(
            ProjectRepository projectRepository,
            BenchmarkAnalysisRepository benchmarkAnalysisRepository,
            @Qualifier("apiRestTemplate") RestTemplate restTemplate
    ) {
        this.projectRepository = projectRepository;
        this.benchmarkAnalysisRepository = benchmarkAnalysisRepository;
        this.restTemplate = restTemplate;
    }

    public StorageAssetListResponse listBenchmarkSourceAssets(UUID projectId, UUID userId) {
        BenchmarkAnalysis analysis = latestOwnedAnalysis(projectId, userId);
        String sourcePrefix = sourcePrefix(analysis);

        if (!isConfigured()) {
            return new StorageAssetListResponse(projectId, false, bucket, sourcePrefix, List.of());
        }

        Map<String, StorageAssetResponse> assetsByPath = new LinkedHashMap<>();
        listPrefix(sourcePrefix).forEach(asset -> assetsByPath.put(asset.path(), asset));
        listPrefix(sourcePrefix + "/scene_captures").forEach(asset -> assetsByPath.put(asset.path(), asset));

        return new StorageAssetListResponse(
                projectId,
                true,
                bucket,
                sourcePrefix,
                assetsByPath.values().stream()
                        .filter(asset -> isAllowedBenchmarkSourcePath(asset.path(), sourcePrefix))
                        .toList()
        );
    }

    public DeleteStorageAssetsResponse deleteBenchmarkSourceAssets(UUID projectId, UUID userId, List<String> rawPaths) {
        BenchmarkAnalysis analysis = latestOwnedAnalysis(projectId, userId);
        String sourcePrefix = sourcePrefix(analysis);

        if (!isConfigured()) {
            throw new BusinessException(ErrorCode.SERVER_CONFIG_ERROR, "Supabase Storage 설정이 없어 삭제할 수 없습니다.");
        }

        List<String> paths = normalizeRequestedPaths(rawPaths, sourcePrefix);
        if (paths.isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "삭제할 storage path를 선택해야 합니다.");
        }

        paths.forEach(path -> {
            if (!isAllowedBenchmarkSourcePath(path, sourcePrefix)) {
                throw new BusinessException(ErrorCode.ACCESS_DENIED, "현재 project의 benchmark source asset만 삭제할 수 있습니다: " + path);
            }
        });

        List<StorageAssetResponse> deletedAssets = deletePaths(paths);
        return new DeleteStorageAssetsResponse(projectId, bucket, paths, paths.size(), deletedAssets);
    }

    private BenchmarkAnalysis latestOwnedAnalysis(UUID projectId, UUID userId) {
        projectRepository.findByProjectIdAndUserId(projectId, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "project를 찾을 수 없습니다."));
        return benchmarkAnalysisRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "benchmark 분석 결과가 아직 없습니다."));
    }

    private String sourcePrefix(BenchmarkAnalysis analysis) {
        UUID benchmarkSubmissionId = analysis.getBenchmarkSubmissionId();
        if (benchmarkSubmissionId == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "benchmark submission id가 없어 storage asset을 찾을 수 없습니다.");
        }
        return "sources/" + benchmarkSubmissionId;
    }

    private boolean isConfigured() {
        return StringUtils.hasText(supabaseUrl) && StringUtils.hasText(supabaseServiceKey) && StringUtils.hasText(bucket);
    }

    private List<StorageAssetResponse> listPrefix(String prefix) {
        try {
            Map<String, Object> body = Map.of(
                    "prefix", prefix,
                    "limit", 100,
                    "offset", 0,
                    "sortBy", Map.of("column", "name", "order", "asc")
            );

            ResponseEntity<List<Map<String, Object>>> response = restTemplate.exchange(
                    storageApiUrl("/object/list/" + encodePathSegment(bucket)),
                    HttpMethod.POST,
                    new HttpEntity<>(body, storageHeaders()),
                    new ParameterizedTypeReference<>() {
                    }
            );

            List<Map<String, Object>> objects = response.getBody() != null ? response.getBody() : List.of();
            return objects.stream()
                    .map(object -> toAsset(prefix, object))
                    .filter(Objects::nonNull)
                    .toList();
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
        String path = normalizeObjectPath(prefix, name);
        if (path.endsWith("/scene_captures") || path.equals(prefix + "/scene_captures")) {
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

    private List<String> normalizeRequestedPaths(List<String> rawPaths, String sourcePrefix) {
        Set<String> normalized = new LinkedHashSet<>();
        for (String rawPath : rawPaths) {
            String path = normalizeObjectPath(sourcePrefix, rawPath);
            if (StringUtils.hasText(path)) {
                normalized.add(path);
            }
        }
        return new ArrayList<>(normalized);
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

    private boolean isAllowedBenchmarkSourcePath(String path, String sourcePrefix) {
        return path.startsWith(sourcePrefix + "/") && SAFE_BENCHMARK_SOURCE_PATH.matcher(path).matches();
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
        return stripTrailingSlash(supabaseUrl)
                + "/storage/v1/object/public/"
                + encodePathSegment(bucket)
                + "/"
                + UriUtils.encodePath(path, StandardCharsets.UTF_8);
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
        if (path.endsWith("/thumbnail.jpg")) {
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
