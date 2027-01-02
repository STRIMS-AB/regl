package dev.regl.cli;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.AbstractConstruct;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.Tag;

import com.fasterxml.jackson.core.JsonLocation;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;

import dev.regl.Documents;

final class YamlDocuments {

    private YamlDocuments() {
    }

    /** Text after the root value fails the decode (§13): Jackson would otherwise read the first value only. */
    private static final ObjectMapper JSON_MAPPER = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    /** Schema decoding rejects a repeated object key (§12), which a permissive decoder would silently keep-last. */
    private static final ObjectMapper STRICT_JSON_MAPPER = JSON_MAPPER.copy()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);

    /** The parts of a Jackson message that speak of Jackson rather than of the text. */
    private static final Pattern PARSER_INTERNALS = Pattern.compile(
            " \\(start marker at \\[Source:[^\\]]*\\]\\)"
                    + "|: enable `[^`]*` to allow"
                    + "| \\(not recognized as one since Feature '[^']*' not enabled for parser\\)"
                    + "|, from `[^`]*`");

    /**
     * YAML 1.1 reads an unquoted {@code 2026-01-02} as a timestamp, a kind the
     * document model does not have (§2): it stays the text that was written.
     */
    private static final class DocumentConstructor extends SafeConstructor {
        DocumentConstructor(LoaderOptions options) {
            super(options);
            yamlConstructors.put(Tag.TIMESTAMP, new AbstractConstruct() {
                @Override
                public Object construct(Node node) {
                    return ((ScalarNode) node).getValue();
                }
            });
        }
    }

    static Object decode(String text) {
        Yaml yaml = new Yaml(new DocumentConstructor(new LoaderOptions()));
        List<Object> documents = new ArrayList<>();
        try {
            for (Object document : yaml.loadAll(text)) {
                documents.add(document);
                if (documents.size() > 1) break;
            }
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Invalid YAML document: " + e.getMessage(), e);
        }
        if (documents.size() != 1) {
            throw new IllegalArgumentException(
                    "Expected exactly one YAML document, found " + documents.size() + ".");
        }
        return documents.get(0);
    }

    static Object decode(Format format, String text) {
        try {
            return switch (format) {
                case JSON -> JSON_MAPPER.readValue(text, new TypeReference<Object>() {});
                case YAML -> decode(text);
                case PROPERTIES -> Documents.fromProperties(text);
            };
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid JSON document: " + jsonReason(e), e);
        }
    }

    /**
     * A JSON decode error as the one line §14 promises: the reason, line and
     * column, without the parser's own class, feature and source names.
     */
    private static String jsonReason(JsonProcessingException e) {
        String reason = e.getOriginalMessage();
        if (reason.startsWith("Trailing token")) {
            reason = "Unexpected text after the end of the JSON value";
        } else if (reason.startsWith("No content to map")) {
            reason = "No JSON value in the text";
        }
        reason = PARSER_INTERNALS.matcher(reason).replaceAll("").replaceAll("\\s+", " ");
        JsonLocation at = e.getLocation();
        if (at == null || at.getLineNr() < 1) return reason + ".";
        return reason + " at line " + at.getLineNr() + ", column " + Math.max(1, at.getColumnNr()) + ".";
    }

    /**
     * Decodes a schema file: like a document, but a repeated object key is a load
     * error rather than a silent keep-last, because {@code fields} is keyed by
     * path and a duplicate key is a duplicate path (§12).
     */
    static Object decodeSchema(Format format, String text) {
        try {
            return switch (format) {
                case JSON -> STRICT_JSON_MAPPER.readValue(text, new TypeReference<Object>() {});
                case YAML -> decodeStrictYaml(text);
                case PROPERTIES -> Documents.fromProperties(text);
            };
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid JSON schema: " + jsonReason(e), e);
        }
    }

    private static Object decodeStrictYaml(String text) {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        Yaml yaml = new Yaml(new DocumentConstructor(options));
        List<Object> documents = new ArrayList<>();
        try {
            for (Object document : yaml.loadAll(text)) {
                documents.add(document);
                if (documents.size() > 1) break;
            }
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Invalid YAML schema: " + e.getMessage(), e);
        }
        if (documents.size() != 1) {
            throw new IllegalArgumentException(
                    "Expected exactly one YAML document, found " + documents.size() + ".");
        }
        return documents.get(0);
    }
}