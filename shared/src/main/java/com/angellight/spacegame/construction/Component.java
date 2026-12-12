package com.angellight.spacegame.construction;

import com.angellight.spacegame.MassProperties;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.physics.ReferenceFrame;

/** Construction participant with local geometry and mass properties, independent of physical integration. */
public interface Component extends ReferenceFrame, MassProperties {
    /** {@return the physical region occupied in this component's local coordinates} */
    Geometry getGeometry();
}
