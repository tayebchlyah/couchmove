package com.github.couchmove;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import picocli.CommandLine;
import picocli.CommandLine.ParseResult;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;

class CouchmoveCommandTest {

    private final StringWriter out = new StringWriter();

    private final CommandLine commandLine = new CommandLine(new CouchmoveCommand()).setOut(new PrintWriter(out));

    @Test
    void should_print_version() {
        assertThat(commandLine.execute("--version")).isZero();
        assertThat(out.toString()).startsWith("Couchmove ").doesNotContain("1.0");
    }

    @ParameterizedTest
    @ValueSource(strings = {"-h", "--help"})
    void should_print_help(String option) {
        assertThat(commandLine.execute(option)).isZero();
        assertThat(out.toString()).contains("Usage: couchmove", "--help", "--version");
    }

    @ParameterizedTest
    @ValueSource(strings = {"-V", "--variable"})
    void should_read_variables(String option) {
        ParseResult result = commandLine.parseArgs("-U", "url", "-u", "user", "-p", "password", "-b", "bucket", "-c", "path", option, "key=value");
        assertThat(result.<Object>matchedOptionValue("--variable", null)).isEqualTo(Collections.singletonMap("key", "value"));
    }
}
