package dev.regl.cli;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.PrintWriter;
import java.io.StringWriter;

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
}
