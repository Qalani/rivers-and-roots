package dev.riversandroots;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TreeSet;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.nbt.StringNbtReader;

/**
 * Committed save fixtures, stored as readable SNBT under {@code src/test/resources/fixtures}.
 *
 * <p>Each fixture was written by the code before restoration was generalised beyond rivers. Regenerate one only
 * after a reviewed, deliberate save-format change, with
 * {@code RIVERS_UPDATE_FIXTURES=1 ./gradlew test --tests '<the test>' --rerun -x runGameTest}.
 */
public final class NbtFixtures {
    private NbtFixtures() {}

    public static boolean updating() {
        return "1".equals(System.getenv("RIVERS_UPDATE_FIXTURES"));
    }

    public static NbtCompound read(String name) {
        try (var in = NbtFixtures.class.getResourceAsStream("/fixtures/" + name)) {
            assertNotNull(in, "Missing fixture " + name);
            return StringNbtReader.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (CommandSyntaxException e) {
            throw new AssertionError("Fixture " + name + " is not valid SNBT", e);
        }
    }

    public static void write(String name, NbtCompound nbt) {
        String text = pretty(nbt);
        try {
            assertEquals(nbt, StringNbtReader.parse(text), "Fixture text must read back exactly");
            Path path = Path.of("src/test/resources/fixtures", name);
            Files.createDirectories(path.getParent());
            Files.writeString(path, text, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (CommandSyntaxException e) {
            throw new AssertionError("Formatted fixture is not valid SNBT", e);
        }
    }

    /** Sorted, indented SNBT; scalars and arrays use vanilla's own SNBT text. */
    public static String pretty(NbtCompound nbt) {
        StringBuilder out = new StringBuilder();
        append(out, nbt, 0);
        return out.append('\n').toString();
    }

    private static void append(StringBuilder out, NbtElement element, int depth) {
        if (element instanceof NbtCompound compound && !compound.isEmpty()) {
            out.append("{\n");
            var keys = new TreeSet<>(compound.getKeys());
            int i = 0;
            for (String key : keys) {
                indent(out, depth + 1)
                        .append(key.matches("[A-Za-z0-9._+-]+") ? key : NbtString.escape(key))
                        .append(": ");
                append(out, compound.get(key), depth + 1);
                out.append(++i < keys.size() ? ",\n" : "\n");
            }
            indent(out, depth).append('}');
        } else if (element instanceof NbtList list && !list.isEmpty()) {
            out.append("[\n");
            for (int i = 0; i < list.size(); i++) {
                indent(out, depth + 1);
                append(out, list.get(i), depth + 1);
                out.append(i + 1 < list.size() ? ",\n" : "\n");
            }
            indent(out, depth).append(']');
        } else out.append(element.toString());
    }

    private static StringBuilder indent(StringBuilder out, int depth) {
        return out.append("    ".repeat(depth));
    }
}
