package com.angellight.spacegame;

import static org.junit.jupiter.api.Assertions.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import com.angellight.engine.Registry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.CircleCollider;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationParser;
import com.angellight.spacegame.serialization.SerializationRegistry;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.ship.FlightController;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.StarSystem;
import com.angellight.spacegame.world.Universe;

class GameSerializationTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void configuredFlightControllerGainsSurviveGameStateRoundTrip() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        FlightController.Configuration configuration = new FlightController.Configuration(7.5, 4.25);
        SpaceShip ship = new SpaceShip(state.identification, state.physics, configuration);
        state.addPlayer(1, ship);
        GameState restored = load(save(state));
        assertEquals(configuration, restored.getPlayer(1).spacecraft().getFlightControllerConfiguration());
    }

    @Test
    void completeRoundTripsPreserveEveryWorldAndSimulationContinuesExactly() {
        for (SimulationEnvironment environment : SimulationEnvironment.values()) {
            GameState original = GameInitializer.create(environment);
            SpaceShip ship = original.getPlayer(1).spacecraft();
            SpaceShipIntent burn = new SpaceShipIntent(0.026000000000000002, -0.5);
            GameSimulation initial = new GameSimulation(original);
            initial.advance(0.03, 17, Map.of(1L, burn));
            ship.physicalBody.addForce(0.12, -0.04);
            ship.physicalBody.addTorque(0.03);
            String saved = save(original);
            long count = original.identification.getCurrentCount();
            GameState restored = load(saved);
            assertEquals(count, original.identification.getCurrentCount(), "Loading must not change the original allocator");
            assertEquals(count, restored.identification.getCurrentCount(), "Restoration must not issue replacement IDs");
            assertEquals(saved, save(restored));
            assertState(original, restored);
            assertSharedReferences(restored);
            GameSimulation a = new GameSimulation(original);
            GameSimulation b = new GameSimulation(restored);
            for (int step = 0; step < 12; step++) {
                SpaceShipIntent command = step % 3 == 0 ? SpaceShipIntent.NONE : burn;
                a.advance(0.0125, 13, Map.of(1L, command));
                b.advance(0.0125, 13, Map.of(1L, command));
                assertState(original, restored);
                assertEquals(save(original), save(restored));
            }
        }
    }

    @Test
    void reorderedDefinitionsMembershipBareBodiesAndUnregisteredOwnedBodiesRetainIdentity() {
        GameState original = GameInitializer.create(SimulationEnvironment.SOLAR_SYSTEM);
        SpaceShip player = original.getPlayer(1).spacecraft();
        SpaceShip second = new SpaceShip(original.physics.getIdentification(), original.physics);
        second.physicalBody.setPosition(9e8, -2e8);
        second.physicalBody.setCollider(null);
        original.addPlayer(55, second);
        SpaceShip unregistered = new SpaceShip(original.physics.getIdentification(), original.physics);
        unregistered.physicalBody.setPosition(-5e8, 2e8);
        original.registerSpacecraft(unregistered);
        original.physics.bodies.remove(unregistered.physicalBody);
        PhysicalBody bare = new PhysicalBody(original.identification, 9.25);
        bare.setPosition(4e8, 5e8);
        bare.setVelocity(3, 4);
        bare.setCollider(new CircleCollider(4.25, 0.7, 0.5));
        original.physics.bodies.add(bare);
        original.physics.bodies.remove(player.physicalBody);
        original.physics.bodies.add(player.physicalBody);
        firstCelestial(original).physicalBody.setCollider(null);
        String text = saveWithReversedDefinitions(original);
        GameState restored = load(text);
        assertState(original, restored);
        assertSharedReferences(restored);
        assertNull(restored.getPlayer(55).spacecraft().physicalBody.getCollider());
        assertNull(firstCelestial(restored).physicalBody.getCollider());
        assertEquals(original.physics.bodies.size(), restored.physics.bodies.size());
        assertFalse(contains(restored.physics.bodies, thirdShip(restored).physicalBody));
        assertEquals(2, count(restored.players));
        assertEquals(save(original), save(restored));
        GameSimulation a = new GameSimulation(original);
        GameSimulation b = new GameSimulation(restored);
        Map<Long, SpaceShipIntent> commands = Map.of(1L, new SpaceShipIntent(0.02, 0.5), 55L, new SpaceShipIntent(0.04, 0.5));
        a.advance(0.04, 11, commands);
        b.advance(0.04, 11, commands);
        assertState(original, restored);
    }

    @Test
    void emptyStateAndEmptyCollectionsRoundTrip() {
        GameState original = new GameState(SimulationEnvironment.EMPTY_SPACE);
        GameState restored = load(save(original));
        assertEquals(save(original), save(restored));
        assertEquals(0, restored.physics.bodies.size());
        assertEquals(0, restored.universe.starSystems.size());
        assertEquals(0, count(restored.players));
        assertEquals(0, count(restored.spacecraft));
        new GameSimulation(restored).step(0.1, Map.of());
        assertEquals(0.1, restored.getSimulationSeconds());
    }

    @Test
    void individualCodecsHandlePrecisionOptionalColliderAndPendingState() {
        SerializationRegistry registry = GameSerialization.createRegistry();
        PhysicalBody body = new PhysicalBody(TEST_IDS, 2.0000000000000004);
        body.setPosition(1.2345678901234567e100, -3.456789012345678e-90);
        body.setVelocity(-0.0, 42.5);
        body.setAcceleration(0.125, -0.25);
        body.setHeading(new Angle2D(0.7));
        body.setMomentOfInertia(19.5);
        body.setAngularVelocity(0.02);
        body.setAngularAcceleration(-0.04);
        body.addForce(0.75, -0.125);
        body.addTorque(0.33);
        body.setCollider(null);
        SerializationBuffer buffer = new SerializationBuffer();
        buffer.put("Body", body);
        DataNode parsed = SerializationParser.parse(buffer.toString());
        DataNode bound = registry.bind(parsed);
        bound.context().setService(IDGenerator.class, copyGenerator(TEST_IDS));
        PhysicalBody restored = bound.get("Body").asObject(PhysicalBody.class);
        assertEquals(body.getID(), restored.getID());
        assertNull(restored.getCollider());
        GameSimulationTest.exactBody(body, restored);
        body.setCollider(new CircleCollider(2.5, 0.9, 0.4));
        buffer = new SerializationBuffer();
        buffer.put("Body", body);
        bound = registry.bind(SerializationParser.parse(buffer.toString()));
        bound.context().setService(IDGenerator.class, copyGenerator(TEST_IDS));
        restored = bound.get("Body").asObject(PhysicalBody.class);
        assertEquals(2.5, restored.getCollider().getRadius());
        assertEquals(0.9, restored.getCollider().getStaticFriction());
        assertEquals(0.4, restored.getCollider().getKineticFriction());
        GameSimulationTest.exactBody(body, restored);
    }

    @Test
    void idAllocatorAdvancesWithoutAllocatingReplacementIds() {
        GameState original = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        String originalText = save(original);
        long highID = original.identification.getCurrentCount() + 10000;
        String changed = replaceOnce(originalText, "ID:" + original.getID() + "\n", "ID:" + highID + "\n");
        changed = replaceOnce(changed, "NextID:" + original.identification.getCurrentCount() + "\n", "NextID:" + (highID + 1) + "\n");
        GameState restored = load(changed);
        assertEquals(highID, restored.getID());
        assertEquals(highID + 1, restored.identification.getCurrentCount());
        PhysicalBody next = new PhysicalBody(restored.identification, 1);
        assertEquals(highID + 1, next.getID());
    }

    @Test
    void allocatorWatermarkRestoresPreviouslyIssuedIdsNotPresentInTheState() {
        GameState original = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        String saved = save(original);
        long current = original.identification.getCurrentCount();
        long savedWatermark = current + 12000;
        String changed = replaceOnce(saved, "NextID:" + current + "\n", "NextID:" + savedWatermark + "\n");
        GameState restored = load(changed);
        assertEquals(original.getID(), restored.getID());
        assertEquals(savedWatermark, restored.identification.getCurrentCount());
        assertEquals(current, original.identification.getCurrentCount());
        assertEquals(savedWatermark, new PhysicalBody(restored.identification, 1).getID());
        assertTrue(restored.identification.getCurrentCount() > savedWatermark);
    }

    @Test
    void failedAndSuccessfulLoadsNeverChangeOtherStatesAllocators() {
        GameState original = GameInitializer.create(SimulationEnvironment.SINGLE_PLANET);
        GameState independent = GameInitializer.create(SimulationEnvironment.SINGLE_PLANET);
        String saved = save(original);
        String independentBefore = save(independent);
        long originalCount = original.identification.getCurrentCount();
        long independentCount = independent.identification.getCurrentCount();
        long shipID = original.getFirstPlayer().spacecraft().getID();

        // Failure occurs late, after most objects were reconstructed with a large watermark.
        String invalid = replaceOnce(saved, "NextID:" + originalCount + "\n", "NextID:900000\n");
        invalid = replaceOnce(invalid, "SpaceCraftID:" + shipID + "\n", "SpaceCraftID:899999\n");
        assertThrows(IllegalArgumentException.class, new Load(invalid));
        assertEquals(originalCount, original.identification.getCurrentCount());
        assertEquals(independentCount, independent.identification.getCurrentCount());
        assertEquals(saved, save(original));
        assertEquals(independentBefore, save(independent));

        GameState restored = load(saved);
        assertNotSame(original.identification, restored.identification);
        assertEquals(originalCount, restored.identification.getCurrentCount());
        new GameSimulation(restored).step(0.001, Map.of());
        assertEquals(0, original.getSimulationSeconds());
        assertEquals(0, independent.getSimulationSeconds());
        assertEquals(originalCount, original.identification.getCurrentCount());
        assertEquals(independentCount, independent.identification.getCurrentCount());
        assertEquals(originalCount, new PhysicalBody(restored.identification, 1).getID());
        assertEquals(originalCount, new PhysicalBody(original.identification, 1).getID());
        assertEquals(independentCount, independent.identification.getCurrentCount());
    }

    @Test
    void rejectsWatermarksThatDoNotCoverAllSerializedIds() {
        GameState original = GameInitializer.create(SimulationEnvironment.SOLAR_SYSTEM);
        String saved = save(original);
        long watermark = original.identification.getCurrentCount();
        String tooSmall = replaceOnce(saved, "NextID:" + watermark + "\n", "NextID:1\n");
        String negative = replaceOnce(saved, "NextID:" + watermark + "\n", "NextID:-1\n");
        assertThrows(IllegalArgumentException.class, new Load(tooSmall));
        assertThrows(IllegalArgumentException.class, new Load(negative));
        assertEquals(watermark, original.identification.getCurrentCount());
    }

    @Test
    void freshJvmRestoresWatermarkAndContinuesWithoutIssuingReplacementIds() throws Exception {
        GameState state = GameInitializer.create(SimulationEnvironment.SOLAR_SYSTEM);
        // Reserve a no-longer-live ID to make the saved watermark exceed all state IDs.
        new PhysicalBody(state.identification, 1);
        String text = save(state);
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String classpath = String.join(File.pathSeparator, location(GameState.class), location(SerializationReloadProbe.class), location(Registry.class));
        Path output = Path.of("build", "reports", "serialization-reload-probe.log");
        Path input = Path.of("build", "reports", "serialization-reload-input.txt");
        Files.createDirectories(output.getParent());
        Files.writeString(input, Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8)));
        Process process = new ProcessBuilder(java, "-Djava.awt.headless=true", "-cp", classpath, SerializationReloadProbe.class.getName(), input.toAbsolutePath().toString()).redirectErrorStream(true).redirectOutput(output.toFile()).start();
        try {
            assertTrue(process.waitFor(20, TimeUnit.SECONDS), "Reload probe timed out");
            String log = Files.readString(output);
            assertEquals(0, process.exitValue(), log);
            assertTrue(log.contains("RELOAD_OK"), log);
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    @Test
    void invalidIdsReferencesAndCollectionsAreRejected() {
        GameState state = GameInitializer.create(SimulationEnvironment.SOLAR_SYSTEM);
        String saved = save(state);
        String duplicate = replaceOnce(saved, "ID:" + state.getID() + "\n", "ID:" + state.physics.getID() + "\n");
        assertThrows(IllegalArgumentException.class, new Load(duplicate));
        SpaceShip ship = state.getPlayer(1).spacecraft();
        String missingBody = replaceOnce(saved, "PhysicalBodyID:" + ship.physicalBody.getID() + "\n", "PhysicalBodyID:9223372036854775806\n");
        assertThrows(IllegalArgumentException.class, new Load(missingBody));
        String wrongType = replaceOnce(saved, "PhysicalBodyID:" + ship.physicalBody.getID() + "\n", "PhysicalBodyID:" + state.physics.getID() + "\n");
        assertThrows(IllegalArgumentException.class, new Load(wrongType));
        String missingPlayers = replaceOnce(saved, "Players{", "AbsentPlayers{");
        assertThrows(IllegalArgumentException.class, new Load(missingPlayers));
        String badSize = replaceOnce(saved, "Size:" + state.physics.bodies.size() + "\n", "Size:999\n");
        assertThrows(IllegalArgumentException.class, new Load(badSize));
        String negative = replaceOnce(saved, "ID:" + state.getID() + "\n", "ID:-1\n");
        assertThrows(IllegalArgumentException.class, new Load(negative));
        String unknownPlayerShip = replaceOnce(saved, "SpaceCraftID:" + ship.getID() + "\n", "SpaceCraftID:9223372036854775806\n");
        assertThrows(IllegalArgumentException.class, new Load(unknownPlayerShip));
        String wrongRegistry = replaceOnce(saved, "PhysicsRegistryID:" + state.physics.getID() + "\n", "PhysicsRegistryID:" + ship.physicalBody.getID() + "\n");
        assertThrows(IllegalArgumentException.class, new Load(wrongRegistry));
        String sharedOwner = replaceOnce(saved, "PhysicalBodyID:" + ship.physicalBody.getID() + "\n", "PhysicalBodyID:" + firstCelestial(state).physicalBody.getID() + "\n");
        assertThrows(IllegalArgumentException.class, new Load(sharedOwner));
        GameState incomplete = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        incomplete.physics.bodies.add(new CustomBody(incomplete.identification));
        assertThrows(IllegalArgumentException.class, new Save(incomplete));
        GameState overridden = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        overridden.physics.bodies.add(new CustomCodecBody(overridden.identification));
        assertThrows(IllegalArgumentException.class, new Save(overridden));
    }

    @Test
    void separateLoadsShareNoInstancesAndRegistriesMustBeExplicitlyConfigured() {
        GameState original = GameInitializer.create(SimulationEnvironment.SINGLE_PLANET);
        String saved = save(original);
        GameState first = load(saved);
        GameState second = load(saved);
        assertNotSame(first, second);
        assertNotSame(first.identification, second.identification);
        assertNotSame(first.identification, original.identification);
        assertEquals(first.identification.getCurrentCount(), second.identification.getCurrentCount());
        assertNotSame(first.physics, second.physics);
        assertNotSame(first.getPlayer(1).spacecraft(), second.getPlayer(1).spacecraft());
        assertEquals(first.getID(), second.getID());
        assertEquals(first.physics.getID(), second.physics.getID());
        DataNode tree = SerializationParser.parse(saved);
        SerializationRegistry empty = new SerializationRegistry();
        assertThrows(IllegalArgumentException.class, new MissingCodec(empty, tree.get("GameState")));
    }

    @Test
    void stateCannotAdoptAnotherStatesGeneratorAndMixedRegistryCannotBeSaved() {
        GameState first = GameInitializer.create(SimulationEnvironment.SINGLE_PLANET);
        GameState second = GameInitializer.create(SimulationEnvironment.SINGLE_PLANET);
        long count = first.identification.getCurrentCount();
        assertThrows(IllegalArgumentException.class, new Adopt(first));
        assertEquals(count, first.identification.getCurrentCount());
        first.physics.bodies.add(second.getFirstPlayer().spacecraft().physicalBody);
        assertThrows(IllegalArgumentException.class, new Save(first));
    }

    @Test
    void adoptingAnExistingRegistryRejectsBodiesFromAnotherSequence() {
        IDGenerator identification = new IDGenerator();
        PhysicsRegistry physics = new PhysicsRegistry(identification);
        Universe universe = new Universe(identification);
        physics.bodies.add(new PhysicalBody(new IDGenerator(), 1));
        assertThrows(IllegalArgumentException.class, new AdoptContents(identification, universe, physics));
    }

    @Test
    void sameRegisteredCodecCanBeUsedForSequentialAndSeparateBoundLoads() {
        GameState original = GameInitializer.create(SimulationEnvironment.SINGLE_PLANET);
        DataNode parsed = SerializationParser.parse(save(original));
        SerializationRegistry registry = GameSerialization.createRegistry();
        GameState first = registry.bind(parsed).get("GameState").asObject(GameState.class);
        GameState second = registry.bind(parsed).get("GameState").asObject(GameState.class);
        assertNotSame(first.physics, second.physics);
        assertSame(first.physics, first.getPlayer(1).spacecraft().getPhysicsRegistry());
        assertSame(second.physics, second.getPlayer(1).spacecraft().getPhysicsRegistry());
        assertNotSame(first.getPlayer(1).spacecraft().physicalBody, second.getPlayer(1).spacecraft().physicalBody);
    }

    private static IDGenerator copyGenerator(IDGenerator original) {
        SerializationBuffer buffer = new SerializationBuffer();
        buffer.put("Identification", original);
        DataNode parsed = SerializationParser.parse(buffer.toString());
        return GameSerialization.createRegistry().bind(parsed).get("Identification").asObject(IDGenerator.class);
    }

    private static String save(GameState state) {
        SerializationBuffer buffer = new SerializationBuffer();
        buffer.put("GameState", state);
        return buffer.toString();
    }

    private static String location(Class<?> type) throws Exception {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }

    private static GameState load(String text) {
        return GameSerialization.createRegistry().bind(SerializationParser.parse(text)).get("GameState").asObject(GameState.class);
    }

    private static String saveWithReversedDefinitions(GameState state) {
        List<PhysicalBody> definitions = new ArrayList<>();
        IdentityHashMap<PhysicalBody, Boolean> seen = new IdentityHashMap<>();
        for (PhysicalBody body : state.physics.bodies) add(body, definitions, seen);
        for (StarSystem system : state.universe.starSystems) for (CelestialBody body : system.bodies) add(body.physicalBody, definitions, seen);
        for (SpaceShip ship : state.spacecraft) add(ship.physicalBody, definitions, seen);
        Collections.reverse(definitions);
        SerializationBuffer data = new SerializationBuffer();
        data.put("Environment", state.getEnvironment());
        data.put("Players", state.players);
        data.put("SimulationSeconds", state.getSimulationSeconds());
        data.put("SpaceCraft", state.spacecraft);
        data.put("Universe", state.universe);
        data.put("PhysicsRegistry", state.physics.getCodec().serialize(state.physics, definitions));
        data.put("Identification", state.identification);
        data.put("ID", state.getID());
        SerializationBuffer root = new SerializationBuffer();
        root.put("GameState", data);
        return root.toString();
    }

    private static void add(PhysicalBody body, List<PhysicalBody> values, IdentityHashMap<PhysicalBody, Boolean> seen) {
        if (seen.put(body, Boolean.TRUE) == null) {
            values.add(body);
        }
    }

    private static String replaceOnce(String input, String expected, String replacement) {
        int at = input.indexOf(expected);
        if (at < 0) {
            throw new AssertionError("Missing " + expected);
        }
        return input.substring(0, at) + replacement + input.substring(at + expected.length());
    }

    private static void assertState(GameState expected, GameState actual) {
        assertEquals(expected.getID(), actual.getID());
        assertEquals(expected.getEnvironment(), actual.getEnvironment());
        assertEquals(expected.getSimulationSeconds(), actual.getSimulationSeconds());
        assertEquals(expected.physics.getID(), actual.physics.getID());
        assertEquals(expected.universe.getID(), actual.universe.getID());
        assertEquals(expected.physics.bodies.size(), actual.physics.bodies.size());
        for (int index = 0; index < expected.physics.bodies.size(); index++) {
            PhysicalBody first = expected.physics.bodies.get(index);
            PhysicalBody second = actual.physics.bodies.get(index);
            assertEquals(first.getID(), second.getID());
            GameSimulationTest.exactBody(first, second);
        }
        assertEquals(count(expected.spacecraft), count(actual.spacecraft));
        assertEquals(count(expected.players), count(actual.players));
        for (GameState.Player player : expected.players) {
            GameState.Player copy = actual.getPlayer(player.id());
            assertEquals(player.getID(), copy.getID());
            assertEquals(player.spacecraft().getID(), copy.spacecraft().getID());
            assertEquals(player.spacecraft().physicalBody.getID(), copy.spacecraft().physicalBody.getID());
        }
    }

    private static void assertSharedReferences(GameState state) {
        assertSame(state.identification, state.universe.getIdentification());
        assertSame(state.identification, state.physics.getIdentification());
        for (PhysicalBody body : state.physics.bodies) assertSame(state.identification, body.getIdentification());
        for (StarSystem system : state.universe.starSystems) {
            assertSame(state.identification, system.getIdentification());
            assertSame(state.physics, system.getPhysicsRegistry());
            CelestialBody star = null;
            CelestialBody planet = null;
            CelestialBody moon = null;
            for (CelestialBody body : system.bodies) {
                assertSame(state.identification, body.getIdentification());
                assertSame(state.identification, body.physicalBody.getIdentification());
                assertSame(system, body.getStarSystem());
                if (contains(state.physics.bodies, body.physicalBody)) {
                    assertSame(body.physicalBody, find(state.physics.bodies, body.physicalBody.getID()));
                }
                if (body.getKind() == CelestialBody.Kind.STAR) {
                    star = body;
                }
                if (body.getKind() == CelestialBody.Kind.PLANET) {
                    planet = body;
                }
                if (body.getKind() == CelestialBody.Kind.MOON) {
                    moon = body;
                }
            }
            if (star != null && planet != null) {
                assertSame(star.physicalBody.getCoordinateFrame(), planet.physicalBody.getReferenceFrame());
            }
            if (planet != null && moon != null) {
                assertSame(planet.physicalBody.getCoordinateFrame(), moon.physicalBody.getReferenceFrame());
            }
        }
        for (SpaceShip ship : state.spacecraft) {
            assertSame(state.identification, ship.getIdentification());
            assertSame(state.identification, ship.physicalBody.getIdentification());
            assertSame(state.physics, ship.getPhysicsRegistry());
            if (contains(state.physics.bodies, ship.physicalBody)) {
                assertSame(ship.physicalBody, find(state.physics.bodies, ship.physicalBody.getID()));
            }
        }
        for (GameState.Player player : state.players) assertTrue(contains(state.spacecraft, player.spacecraft()));
    }

    private static PhysicalBody find(Registry<PhysicalBody> bodies, long id) {
        for (PhysicalBody body : bodies) if (body.getID() == id) {
            return body;
        }
        throw new AssertionError("Missing body " + id);
    }

    private static CelestialBody firstCelestial(GameState state) {
        for (StarSystem system : state.universe.starSystems) for (CelestialBody body : system.bodies) return body;
        throw new AssertionError("Missing celestial body");
    }

    private static SpaceShip thirdShip(GameState state) {
        int index = 0;
        for (SpaceShip ship : state.spacecraft) if (++index == 3) {
            return ship;
        }
        throw new AssertionError("Missing third ship");
    }

    private static int count(Iterable<?> values) { int count = 0; for (@SuppressWarnings("unused") Object value : values) count++; return count; }
    private static boolean contains(Iterable<?> values, Object wanted) { for (Object value : values) if (value == wanted) {
        return true;
    } return false; }

    private static final class CustomBody extends PhysicalBody { private CustomBody(IDGenerator identification) { super(identification, 1); } }
    private static final class CustomCodecBody extends PhysicalBody {
        private CustomCodecBody(IDGenerator identification) { super(identification, 1); }
        @Override public SerializationCodec<PhysicalBody> getCodec() { return new CustomCodec(); }
    }
    private static final class CustomCodec implements SerializationCodec<PhysicalBody> {
        @Override public SerializationBuffer serialize(PhysicalBody body) { return new SerializationBuffer(); }
        @Override public PhysicalBody deserialize(DataNode data) { return new CustomCodecBody(data.context().requireService(IDGenerator.class)); }
    }
    private record Adopt(GameState state) implements Executable { @Override public void execute() { new GameState(state.identification, state.universe, state.physics, state.getEnvironment(), state.getSimulationSeconds()); } }
    private record AdoptContents(IDGenerator identification, Universe universe, PhysicsRegistry physics) implements Executable { @Override public void execute() { new GameState(identification, universe, physics, SimulationEnvironment.EMPTY_SPACE, 0); } }
    private record Load(String text) implements Executable { @Override public void execute() { load(text); } }
    private record Save(GameState state) implements Executable { @Override public void execute() { save(state); } }
    private record MissingCodec(SerializationRegistry registry, DataNode node) implements Executable { @Override public void execute() { registry.deserialize(GameState.class, node); } }
}
