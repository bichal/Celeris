import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the jar includes of others is in NOTICE, and mod lists show the metadata: both have to name the same. */
class CreditsTest {

    /** The name of a work, on the line after a rule and before its address. */
    private static final Pattern WORK = Pattern.compile("^=+\\R(.+)\\Rhttps://", Pattern.MULTILINE);

    @Test
    void everyWorkInTheNoticeIsInTheCreditsOfTheMod() throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));
        while (!Files.exists(root.resolve("NOTICE"))) {
            root = root.getParent();
        }
        List<String> works = WORK.matcher(Files.readString(root.resolve("NOTICE"))).results()
                .map(work -> work.group(1).replaceAll(" \\(.*", "")).toList();
        assertEquals(2, works.size());
        for (String file : List.of("fabric.mod.json", "META-INF/neoforge.mods.toml")) {
            String metadata = Files.readString(root.resolve("src/main/resources").resolve(file));
            works.forEach(work -> assertTrue(metadata.contains(work), work + " in " + file));
        }
    }
}
