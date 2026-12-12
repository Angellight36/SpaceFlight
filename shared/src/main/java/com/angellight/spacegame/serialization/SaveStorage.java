package com.angellight.spacegame.serialization;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

import com.angellight.spacegame.GameSerialization;
import com.angellight.spacegame.GameState;

/** Stores SpaceFlight's serialized states as independent, named files. */
public final class SaveStorage {
    private static final Pattern FILENAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._ -]*");
    private static final Pattern DEVICE_NAME = Pattern.compile("CON|PRN|AUX|NUL|COM[0-9]|LPT[0-9]", Pattern.CASE_INSENSITIVE);
    private final Path saveDirectory;

    /**
     * Uses the supplied directory, creating it on the first save when necessary.
     *
     * @param saveDirectory directory for named saves, normalized to an absolute path
     */
    public SaveStorage(Path saveDirectory) {
        this.saveDirectory = Objects.requireNonNull(saveDirectory, "saveDirectory").toAbsolutePath().normalize();
    }

    /** {@return the absolute, normalized directory used for saves} */
    public Path getSaveDirectory() {
        return saveDirectory;
    }

    /**
     * Lists usable regular filenames in sorted order, without parsing their contents.
     *
     * @return sorted immutable list of eligible regular filenames, empty if the directory does not exist
     * @throws IOException if the path is not a usable directory or directory iteration fails
     */
    public List<String> listSaves() throws IOException {
        try {
            requireDirectory();
        } catch (NoSuchFileException missing) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(saveDirectory)) {
            for (Path entry : entries) {
                String name = entry.getFileName().toString();
                if (isValidFilename(name) && Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) {
                    names.add(name);
                }
            }
        } catch (DirectoryIteratorException error) {
            throw error.getCause();
        }
        names.sort(null);
        return List.copyOf(names);
    }

    /**
     * Captures the state and atomically replaces the destination with the completed file.
     * Call between simulation updates while the caller has exclusive access to the state.
     * A filesystem that cannot perform an atomic move reports an I/O error.
     *
     * @param filename validated single filename within the save directory, without path separators
     * @param state authoritative state captured between simulation updates under exclusive access
     * @throws IllegalArgumentException if the filename is invalid or the state cannot be serialized
     * @throws IOException if the save cannot be written or installed
     */
    public void save(String filename, GameState state) throws IOException {
        write(filename, state, true);
    }

    /**
     * Writes a new save, failing if the filename is already occupied.
     *
     * @param filename validated single filename within the save directory, without path separators
     * @param state authoritative state captured between simulation updates under exclusive access
     * @throws IOException if the destination is occupied or the new save cannot be written
     * @throws IllegalArgumentException if the filename is invalid or the state cannot be serialized
     * @see #save(String, com.angellight.spacegame.GameState)
     */
    public void saveNew(String filename, GameState state) throws IOException {
        write(filename, state, false);
    }

    /** Writes to a sibling temporary file and only then atomically replaces the requested save. */
    private void write(String filename, GameState state, boolean replace) throws IOException {
        Path destination = resolveFilename(filename);
        SerializationBuffer data = new SerializationBuffer();
        data.put("GameState", Objects.requireNonNull(state, "state"));
        String text = data.toString();

        Files.createDirectories(saveDirectory);
        requireDirectory();
        if (replace) {
            try {
                requireRegularFile(destination);
            } catch (NoSuchFileException missing) {
                // This filename has no destination yet.
            }
        }
        Path temporary = Files.createTempFile(saveDirectory, ".spaceflight-write-", ".tmp");
        try {
            Files.writeString(temporary, text, StandardCharsets.UTF_8);
            if (replace) {
                Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
            else {
                Files.move(temporary, destination);
            }
        } catch (IOException | RuntimeException failure) {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException | RuntimeException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    /**
     * Reconstructs an independent state from a named save.
     *
     * @param filename validated single filename within the save directory, without path separators
     * @return independent state with its own reconstructed ID allocator and object definitions
     * @throws IllegalArgumentException if the filename is invalid
     * @throws IOException if the file cannot be read or its contents cannot be deserialized
     */
    public GameState load(String filename) throws IOException {
        Path file = resolveFilename(filename);
        requireDirectory();
        requireRegularFile(file);
        StringWriter text = new StringWriter();
        try (Reader reader = new InputStreamReader(Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS), StandardCharsets.UTF_8.newDecoder())) {
            reader.transferTo(text);
        }
        try {
            DataNode parsed = SerializationParser.parse(text.toString());
            return GameSerialization.createRegistry().bind(parsed).get("GameState").asObject(GameState.class);
        } catch (IllegalArgumentException | IllegalStateException invalid) {
            throw new IOException("Invalid SpaceFlight save " + filename + ": " + invalid.getMessage(), invalid);
        }
    }

    /** Resolves a validated single filename beneath the configured save directory. */
    private Path resolveFilename(String filename) {
        if (!isValidFilename(filename)) {
            throw new IllegalArgumentException("Invalid save filename: " + filename);
        }
        return saveDirectory.resolve(filename);
    }

    /** Rejects blank, reserved, path-containing, or otherwise unsafe save names. */
    private static boolean isValidFilename(String filename) {
        if (filename == null || !FILENAME.matcher(filename).matches()) {
            return false;
        }
        if (filename.endsWith(".") || filename.endsWith(" ")) {
            return false;
        }
        int dot = filename.indexOf('.');
        String stem = dot < 0 ? filename : filename.substring(0, dot).stripTrailing();
        return !DEVICE_NAME.matcher(stem).matches();
    }

    /** Creates the configured directory when absent and rejects a non-directory path. */
    private void requireDirectory() throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(saveDirectory, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isDirectory()) {
            throw new FileSystemException(saveDirectory.toString(), null, "Save path must be a directory");
        }
    }

    /** Rejects directories and other non-regular entries where a save file is expected. */
    private static void requireRegularFile(Path file) throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isRegularFile()) {
            throw new FileSystemException(file.toString(), null, "Save path must be a regular file");
        }
    }
}
