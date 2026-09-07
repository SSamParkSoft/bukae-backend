package com.java.bukae.project.ideation;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.Map;

/** Strict boundary parser for the new public request; legacy Jackson defaults stay unchanged. */
public final class CreateReferenceIdeationRequestDeserializer
        extends StdDeserializer<CreateReferenceIdeationRequest> {
    private static final Set<String> ROOT_KEYS = Set.of("sources");
    private static final Set<String> SOURCE_KEYS = Set.of("sourceId", "referenceAnalysisId");

    public CreateReferenceIdeationRequestDeserializer() {
        super(CreateReferenceIdeationRequest.class);
    }

    @Override
    public CreateReferenceIdeationRequest deserialize(JsonParser parser,
                                                       com.fasterxml.jackson.databind.DeserializationContext context)
            throws IOException {
        if (parser.currentToken() == null) parser.nextToken();
        JsonNode root = parser.getCodec().readTree(parser);
        requireObject(parser, root);
        requireKeys(parser, root, ROOT_KEYS);
        JsonNode sources = root.get("sources");
        if (sources == null || !sources.isArray()) {
            throw JsonMappingException.from(parser, "sources must be an array");
        }
        List<CreateReferenceIdeationRequest.SourceSelection> selections = new ArrayList<>();
        for (JsonNode source : sources) {
            requireObject(parser, source);
            requireKeys(parser, source, SOURCE_KEYS);
            JsonNode sourceId = source.get("sourceId");
            JsonNode referenceAnalysisId = source.get("referenceAnalysisId");
            selections.add(new CreateReferenceIdeationRequest.SourceSelection(
                    sourceId != null && sourceId.isTextual() ? sourceId.textValue() : null,
                    referenceAnalysisId != null && referenceAnalysisId.isTextual() ? referenceAnalysisId.textValue() : null));
        }
        return new CreateReferenceIdeationRequest(selections);
    }

    private void requireObject(JsonParser parser, JsonNode node) throws JsonMappingException {
        if (node == null || !node.isObject()) throw JsonMappingException.from(parser, "request must be an object");
    }

    private void requireKeys(JsonParser parser, JsonNode node, Set<String> expected) throws JsonMappingException {
        Set<String> actual = new java.util.HashSet<>();
        Iterator<String> names = node.fieldNames();
        names.forEachRemaining(actual::add);
        if (!expected.equals(actual)) throw JsonMappingException.from(parser, "request contains unknown fields");
    }
}
