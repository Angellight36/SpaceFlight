package com.angellight.spacegame.serialization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.world.SimulationEnvironment;

class SaveStorageTest {
    @Test
    void firstSaveCreatesDirectoryAndLoadsIndependentWorlds(@TempDir Path root) throws IOException {
        Path directory = root.resolve("profile").resolve("saves");
        SaveStorage storage = new SaveStorage(directory);
        assertEquals(directory.toAbsolutePath(), storage.getSaveDirectory());
        assertEquals(List.of(), storage.listSaves());
        assertFalse(Files.exists(directory));

        GameState original = GameInitializer.create(SimulationEnvironment.SOLAR_SYSTEM);
        new GameSimulation(original).advance(0.125, 8, Map.of());
        storage.save("first flight.save", original);
        assertTrue(Files.isRegularFile(directory.resolve("first flight.save")));
        GameState restored = storage.load("first flight.save");
        GameState secondLoad = storage.load("first flight.save");
        assertEquals(serialized(original), serialized(restored));
        assertEquals(serialized(restored), serialized(secondLoad));
        assertNotSame(original.physics, restored.physics);
        assertNotSame(restored.identification, secondLoad.identification);
        assertNotSame(restored.getPlayer(1).spacecraft(), secondLoad.getPlayer(1).spacecraft());
        new GameSimulation(restored).advance(0.125, 8, Map.of());
        assertEquals(0.25, restored.getSimulationSeconds());
        assertEquals(0.125, secondLoad.getSimulationSeconds());
    }

    @Test
    void listIsSortedAndOverwriteReplacesTheWholeFile(@TempDir Path directory) throws IOException {
        SaveStorage storage = new SaveStorage(directory);
        GameState solar = GameInitializer.create(SimulationEnvironment.SOLAR_SYSTEM);
        GameState empty = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        storage.save("zeta.save", solar);
        storage.save("alpha", empty);
        storage.save("zeta.save", empty);
        assertEquals(serialized(empty), Files.readString(directory.resolve("zeta.save")));
        assertEquals(serialized(empty), serialized(storage.load("zeta.save")));
        assertEquals(2, entryCount(directory));

        Files.createDirectory(directory.resolve("directory.save"));
        Files.writeString(directory.resolve(".spaceflight-write-leftover.tmp"), "unfinished");
        assertEquals(List.of("alpha", "zeta.save"), storage.listSaves());
    }

    @Test
    void invalidFilenamesCannotReadOrWriteOutsideTheDirectory(@TempDir Path root) throws IOException {
        Path outside = Files.writeString(root.resolve("outside.save"), "keep");
        Path directory = root.resolve("saves");
        SaveStorage storage = new SaveStorage(directory);
        GameState state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        List<String> invalid = List.of("", ".", "..", "../outside.save", "..\\outside.save", "folder/file.save", "folder\\file.save", outside.toString(), "C:outside.save", "file.save:stream", "NUL.txt", "bad. ", "bad.");
        for (String name : invalid) {
            assertThrows(IllegalArgumentException.class, new Save(storage, name, state));
            assertThrows(IllegalArgumentException.class, new Load(storage, name));
        }
        assertFalse(Files.exists(directory));
        assertEquals("keep", Files.readString(outside));
    }

    @Test
    void failedOperationsLeaveExistingFilesIntact(@TempDir Path directory) throws IOException {
        SaveStorage storage = new SaveStorage(directory);
        GameState original = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        storage.save("valid.save", original);
        GameState unsupported = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        unsupported.physics.bodies.add(new UnsavableBody(unsupported.identification));
        assertThrows(IllegalArgumentException.class, new Save(storage, "valid.save", unsupported));
        assertThrows(FileAlreadyExistsException.class, new SaveNew(storage, "valid.save", original));
        assertEquals(1, entryCount(directory));
        assertEquals(serialized(original), Files.readString(directory.resolve("valid.save")));

        Path bad = Files.writeString(directory.resolve("bad.save"), "GameState{\nID:bad\n}");
        assertThrows(NoSuchFileException.class, new Load(storage, "missing.save"));
        IOException invalid = assertThrows(IOException.class, new Load(storage, "bad.save"));
        assertTrue(invalid.getMessage().contains("bad.save"));
        assertTrue(invalid.getCause() instanceof IllegalArgumentException);
        Path occupied = Files.createDirectory(directory.resolve("occupied.save"));
        assertThrows(IOException.class, new Save(storage, "occupied.save", original));
        assertTrue(Files.isDirectory(occupied));
        assertEquals("GameState{\nID:bad\n}", Files.readString(bad));
        assertEquals(serialized(original), serialized(storage.load("valid.save")));
    }

    @Test
    void symbolicLinksAreExcludedAndCannotEscapeTheDirectory(@TempDir Path root) throws IOException {
        Path outside = Files.writeString(root.resolve("outside.save"), "keep");
        Path directory = Files.createDirectory(root.resolve("saves"));
        Path link = directory.resolve("link.save");
        try {
            Files.createSymbolicLink(link, outside);
        } catch (IOException | UnsupportedOperationException | SecurityException unavailable) {
            assumeTrue(false, "Symbolic links unavailable: " + unavailable);
        }
        SaveStorage storage = new SaveStorage(directory);
        assertEquals(List.of(), storage.listSaves());
        assertThrows(IOException.class, new Load(storage, "link.save"));
        GameState state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        assertThrows(IOException.class, new Save(storage, "link.save", state));
        assertTrue(Files.isSymbolicLink(link));
        assertEquals("keep", Files.readString(outside));
    }

    private static long entryCount(Path directory) throws IOException {
        try (var entries = Files.list(directory)) {
            return entries.count();
        }
    }

    private static String serialized(GameState state) {
        SerializationBuffer data = new SerializationBuffer();
        data.put("GameState", state);
        return data.toString();
    }

    private record Save(SaveStorage storage, String filename, GameState state) implements Executable {
        @Override
        public void execute() throws IOException {
            storage.save(filename, state);
        }
    }

    private record Load(SaveStorage storage, String filename) implements Executable {
        @Override
        public void execute() throws IOException {
            storage.load(filename);
        }
    }

    private record SaveNew(SaveStorage storage, String filename, GameState state) implements Executable {
        @Override
        public void execute() throws IOException {
            storage.saveNew(filename, state);
        }
    }

    private static final class UnsavableBody extends PhysicalBody {
        private UnsavableBody(IDGenerator identification) {
            super(identification, 1);
        }
    }
}
