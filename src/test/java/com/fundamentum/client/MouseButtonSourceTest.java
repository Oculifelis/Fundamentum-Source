package com.fundamentum.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Mouse buttons by name only. The left button is 0 up to 26.2 and 1 from 26.3, so a raw number makes a screen ignore
 * clicks on one side of that. Reads the sources, because these tests run without the game.
 */
class MouseButtonSourceTest {
    private static final Pattern RAW = Pattern.compile("\\.button\\(\\)\\s*[=!<>]=?\\s*\\d|\\d\\s*[=!]=\\s*\\w+\\.button\\(\\)|new MouseButtonInfo\\(\\s*\\d");

    @Test
    void noScreenComparesAMouseButtonWithANumber() throws IOException {
        List<String> bad = new ArrayList<>();
        int read = 0;
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                read++;
                Matcher m = RAW.matcher(Files.readString(p));
                while (m.find()) bad.add(p.getFileName() + ": " + m.group());
            }
        }
        assertFalse(read == 0, "no sources read");
        assertEquals(List.of(), bad);
    }
}
