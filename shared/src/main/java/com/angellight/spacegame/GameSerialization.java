package com.angellight.spacegame;

import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.InertiaTensor;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.GeometryCodec;
import com.angellight.spacegame.serialization.SerializationRegistry;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.Universe;

/** Explicit registration of the known SpaceFlight codecs; no type discovery or executable metadata is used. */
public final class GameSerialization {
    private static final IDGenerator.Codec IDENTIFICATION = new IDGenerator.Codec();
    private static final Vec3.Codec VECTOR = new Vec3.Codec();
    private static final Quaternion.Codec ROTATION = new Quaternion.Codec();
    private static final CelestialBody.Codec CELESTIAL = new CelestialBody.Codec();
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
        registry.register(Vec3.class, VECTOR);
        registry.register(Quaternion.class, ROTATION);
        registry.register(InertiaTensor.class, new InertiaTensor.Codec());
        registry.register(Geometry.class, GeometryCodec.INSTANCE);
        registry.register(CelestialBody.class, CELESTIAL);
        registry.register(Universe.class, UNIVERSE);
        registry.register(GameState.class, STATE);
        return registry;
    }
}
