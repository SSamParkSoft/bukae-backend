package com.java.bukae.project.service;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class ReferenceCaptureUrlPathResolverTest {

    private static final String SUPABASE_URL = "https://supabase.example.test";
    private static final String BUCKET = "bukae-project-artifacts";
    private static final UUID PROJECT_ID = UUID.fromString("3e6e93cc-3593-42ee-a4e3-1d06e7f6336d");
    private static final UUID GENERATION_REQUEST_ID = UUID.fromString("2d5ce9dc-2f5e-4a6c-979f-112e5cb23f34");
    private static final String OBJECT_PATH = "projects/" + PROJECT_ID
            + "/generations/" + GENERATION_REQUEST_ID
            + "/reference-captures/scene-002-01.webp";

    private final ReferenceCaptureUrlPathResolver resolver =
            new ReferenceCaptureUrlPathResolver(SUPABASE_URL, BUCKET);

    @ParameterizedTest
    @MethodSource("acceptedUrls")
    void resolve_shouldReturnDecodedOwnedObjectPath(String rawSignedUrl) {
        assertThat(resolver.resolve(rawSignedUrl, PROJECT_ID, GENERATION_REQUEST_ID))
                .contains(OBJECT_PATH);
    }

    @ParameterizedTest
    @MethodSource("rejectedUrls")
    void resolve_shouldRejectUntrustedOrMalformedUrls(String rawSignedUrl) {
        assertThat(resolver.resolve(rawSignedUrl, PROJECT_ID, GENERATION_REQUEST_ID))
                .isEmpty();
    }

    @ParameterizedTest
    @MethodSource("rejectedObjectPaths")
    void isExpectedObjectPath_shouldRequireOwnedSafeCapturePath(String objectPath) {
        assertThat(resolver.isExpectedObjectPath(objectPath, PROJECT_ID, GENERATION_REQUEST_ID))
                .isFalse();
    }

    @ParameterizedTest
    @MethodSource("foreignObjectPaths")
    void isExpectedObjectPath_shouldRejectOtherProjectOrGeneration(String objectPath) {
        assertThat(resolver.isExpectedObjectPath(objectPath, PROJECT_ID, GENERATION_REQUEST_ID))
                .isFalse();
    }

    private static Stream<Arguments> acceptedUrls() {
        String route = "/storage/v1/object/sign/" + BUCKET + "/";
        return Stream.of(
                Arguments.of(SUPABASE_URL + route + OBJECT_PATH + "?token=expired"),
                Arguments.of(SUPABASE_URL + route + OBJECT_PATH.replace("/", "%2F") + "?token=expired"),
                Arguments.of(SUPABASE_URL + "/storage/v1/object/sign/"
                        + BUCKET.replace("-", "%2D") + "/" + OBJECT_PATH + "?token=expired"),
                Arguments.of(SUPABASE_URL.toUpperCase() + route + OBJECT_PATH + "?token=expired"),
                Arguments.of(SUPABASE_URL + route + OBJECT_PATH + "?token=expired#ignored-fragment")
        );
    }

    private static Stream<Arguments> rejectedUrls() {
        String route = "/storage/v1/object/sign/" + BUCKET + "/";
        return Stream.of(
                Arguments.of("http://supabase.example.test" + route + OBJECT_PATH),
                Arguments.of("https://other.example.test" + route + OBJECT_PATH),
                Arguments.of("https://supabase.example.test:8443" + route + OBJECT_PATH),
                Arguments.of(SUPABASE_URL + "/storage/v1/object/public/" + BUCKET + "/" + OBJECT_PATH),
                Arguments.of(SUPABASE_URL + "/storage/v1/object/download/" + BUCKET + "/" + OBJECT_PATH),
                Arguments.of(SUPABASE_URL + "/storage/v1/object/sign/other-bucket/" + OBJECT_PATH),
                Arguments.of(SUPABASE_URL + route + OBJECT_PATH.replace(PROJECT_ID.toString(), UUID.randomUUID().toString())),
                Arguments.of(SUPABASE_URL + route + OBJECT_PATH.replace(GENERATION_REQUEST_ID.toString(), UUID.randomUUID().toString())),
                Arguments.of(SUPABASE_URL + route + "projects/" + PROJECT_ID + "/generations/"
                        + GENERATION_REQUEST_ID + "/reference-captures/../scene-002-01.webp"),
                Arguments.of(SUPABASE_URL + route + "projects%2F" + PROJECT_ID + "%2Fgenerations%2F"
                        + GENERATION_REQUEST_ID + "%2Freference-captures%2F%2e%2e%2Fscene-002-01.webp"),
                Arguments.of(SUPABASE_URL + route + "projects%2F..%2Fsecret.webp"),
                Arguments.of(SUPABASE_URL + route + "projects/" + PROJECT_ID + "/generations/"
                        + GENERATION_REQUEST_ID + "/reference-captures/scene-%5C-01.webp"),
                Arguments.of(SUPABASE_URL + route + "projects/" + PROJECT_ID + "/generations/"
                        + GENERATION_REQUEST_ID + "/reference-captures/%252e%252e.webp"),
                Arguments.of(SUPABASE_URL + route + BUCKET),
                Arguments.of(SUPABASE_URL + route + BUCKET + "/"),
                Arguments.of("https://user:password@supabase.example.test" + route + OBJECT_PATH),
                Arguments.of(SUPABASE_URL + "/#fragment-only"),
                Arguments.of(SUPABASE_URL + route + "projects/" + PROJECT_ID + "/generations/"
                        + GENERATION_REQUEST_ID + "/reference-captures//scene-002-01.webp"),
                Arguments.of(SUPABASE_URL + route + "projects/" + PROJECT_ID + "/generations/"
                        + GENERATION_REQUEST_ID + "/reference-captures/./scene-002-01.webp"),
                Arguments.of(SUPABASE_URL + route + "projects/" + PROJECT_ID + "/generations/"
                        + GENERATION_REQUEST_ID + "/reference-captures/a/scene-002-01.webp"),
                Arguments.of(SUPABASE_URL + "/storage/v1/object/sign/" + BUCKET + "/%zz"),
                Arguments.of("not a uri")
        );
    }

    private static Stream<Arguments> rejectedObjectPaths() {
        return Stream.of(
                Arguments.of((Object) null),
                Arguments.of(""),
                Arguments.of("/" + OBJECT_PATH),
                Arguments.of(OBJECT_PATH + "/nested.webp"),
                Arguments.of(OBJECT_PATH.replace("scene-002-01.webp", "scene-002-01.webp/")),
                Arguments.of(OBJECT_PATH.replace("reference-captures/", "reference-captures/../")),
                Arguments.of(OBJECT_PATH.replace("reference-captures/", "reference-captures/./")),
                Arguments.of(OBJECT_PATH.replace("reference-captures/", "reference-captures//")),
                Arguments.of(OBJECT_PATH.replace("scene-002-01.webp", "scene-002-%5c01.webp")),
                Arguments.of(OBJECT_PATH.replace("scene-002-01.webp", "scene-%252e%252e.webp")),
                Arguments.of(OBJECT_PATH.replace("scene-002-01.webp", "scene-%2e%2e.webp"))
        );
    }

    private static Stream<Arguments> foreignObjectPaths() {
        return Stream.of(
                Arguments.of("projects/" + UUID.randomUUID() + "/generations/" + GENERATION_REQUEST_ID
                        + "/reference-captures/scene-002-01.webp"),
                Arguments.of("projects/" + PROJECT_ID + "/generations/" + UUID.randomUUID()
                        + "/reference-captures/scene-002-01.webp"),
                Arguments.of("users/owner/projects/" + PROJECT_ID + "/reference-captures/scene-002-01.webp")
        );
    }
}
