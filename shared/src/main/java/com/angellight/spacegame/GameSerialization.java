package com.angellight.spacegame;

import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.GeometryCodec;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.serialization.SerializationRegistry;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.StarSystem;
import com.angellight.spacegame.world.Universe;

/** Explicit registration of the known SpaceFlight codecs; no type discovery or executable metadata is used. */
public final class GameSerialization {
    private static final IDGenerator.Codec IDENTIFICATION = new IDGenerator.Codec();
    private static final Vec2.Codec VEC2 = new Vec2.Codec();
    private static final Angle2D.Codec ANGLE = new Angle2D.Codec();
    private static final PhysicalBody.Codec BODY = new PhysicalBody.Codec();
    private static final PhysicsRegistry.Codec PHYSICS = new PhysicsRegistry.Codec();
    private static final CelestialBody.Codec CELESTIAL = new CelestialBody.Codec();
    private static final StarSystem.Codec SYSTEM = new StarSystem.Codec();
    private static final Universe.Codec UNIVERSE = new Universe.Codec();
    private static final GameState.Codec STATE = new GameState.Codec();

    private GameSerialization() { }

    /**
     * Creates a fresh registry with all built-in codecs; callers can explicitly add further supported types.
     *
     * @return independently configurable serialization registry with SpaceFlight's built-in codecs
     */
    public static SerializationRegistry createRegistry() {
        SerializationRegistry registry = new SerializationRegistry();
        registry.register(IDGenerator.class, IDENTIFICATION);
        registry.register(Vec2.class, VEC2);
        registry.register(Angle2D.class, ANGLE);
        registry.register(Geometry.class, GeometryCodec.INSTANCE);
        registry.register(PhysicalBody.class, BODY);
        registry.register(PhysicsRegistry.class, PHYSICS);
        registry.register(CelestialBody.class, CELESTIAL);
        registry.register(StarSystem.class, SYSTEM);
        registry.register(Universe.class, UNIVERSE);
        registry.register(GameState.class, STATE);
        return registry;
    }
}
