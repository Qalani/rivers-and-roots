package dev.riversandroots.restoration.core;

/**
 * A task kind qualified by its ecosystem, such as {@code river:riffle} or {@code woodland:deadwood}.
 *
 * <p>{@code saveName} is the name written in saves and receipt keys. River kinds keep their original bare names
 * (such as {@code RIFFLE}) so existing saves and receipts never change; later ecosystems save qualified names.
 */
public record TaskKind(String ecosystem, String path, String saveName, boolean wholeHabitat) {
    /** A local task pays this many Marks once; the whole-habitat goal pays {@link #WHOLE_HABITAT_MARKS}. */
    public static final int LOCAL_MARKS = 5, WHOLE_HABITAT_MARKS = 10;

    public static TaskKind qualified(String ecosystem, String path, boolean wholeHabitat) {
        return new TaskKind(ecosystem, path, ecosystem + ":" + path, wholeHabitat);
    }

    public String qualifiedName() {
        return ecosystem + ":" + path;
    }

    public int marks() {
        return wholeHabitat ? WHOLE_HABITAT_MARKS : LOCAL_MARKS;
    }

    public boolean named(String name) {
        return saveName.equals(name) || qualifiedName().equals(name);
    }
}
