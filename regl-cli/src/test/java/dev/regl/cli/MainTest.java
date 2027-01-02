package dev.regl.cli;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import picocli.CommandLine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Argument handling of the bare {@code regl} command (§14). */
class MainTest {

    private final StringWriter out = new StringWriter();
    private final StringWriter err = new StringWriter();

    private int run(String... args) {
        return new CommandLine(new Main())
                .setOut(new PrintWriter(out, true))
                .setErr(new PrintWriter(err, true))
                .execute(args);
    }

    @Test
    @DisplayName("2 for only one file, saying what is missing")
    void onlyOneFile() {
        assertEquals(2, run("schema.yaml"));
        assertTrue(err.toString().startsWith(
                "Missing an argument: regl needs a schema and a document, but got only 'schema.yaml'."), err.toString());
        assertEquals("", out.toString());
    }

    @Test
    @DisplayName("2 for no files at all, even with options")
    void noFiles() {
        assertEquals(2, run("--quiet"));
        assertTrue(err.toString().startsWith("Missing the schema and the document."), err.toString());
        assertEquals("", out.toString());
    }

    @Test
    @DisplayName("0 for --help, which was asked for")
    void help() {
        assertEquals(0, run("--help"));
        assertTrue(out.toString().startsWith("Usage: regl"), out.toString());
    }

    @Test
    @DisplayName("2 for text after a JSON document or schema, naming its place")
    void trailingText(@TempDir Path dir) throws IOException {
        String schema = "{\"fields\":{\"n\":\"INTEGER\"}}";
        String document = "{\"n\":1}";
        Path goodSchema = Files.writeString(dir.resolve("schema.json"), schema);
        Path goodDocument = Files.writeString(dir.resolve("document.json"), document);
        Path badSchema = Files.writeString(dir.resolve("bad-schema.json"), schema + "\n" + schema);
        Path badDocument = Files.writeString(dir.resolve("bad-document.json"), document + "\ngarbage");

        ByteArrayOutputStream loadErrors = new ByteArrayOutputStream();
        PrintStream errors = new PrintStream(loadErrors, true, StandardCharsets.UTF_8);
        PrintStream ignored = new PrintStream(new ByteArrayOutputStream());

        assertEquals(2, Regl.validate(goodSchema.toString(), badDocument.toString(),
                null, false, false, false, ignored, errors));
        assertTrue(loadErrors.toString(StandardCharsets.UTF_8).contains(" at line 2, column "), loadErrors.toString());

        loadErrors.reset();
        assertEquals(2, Regl.validate(badSchema.toString(), goodDocument.toString(),
                null, false, false, false, ignored, errors));
        assertTrue(loadErrors.toString(StandardCharsets.UTF_8).contains(" at line 2, column "), loadErrors.toString());
    }
}
