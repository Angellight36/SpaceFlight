package com.angellight.spacegame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

class IdentityRegistryTest {
    @Test
    void resolvesOneObjectByIdentityAndChecksTheRequestedRuntimeType() {
        IdentityRegistry identities = new IdentityRegistry();
        IdentityStub object = new IdentityStub(new ID(42));
        identities.register(object);

        assertSame(object, identities.get(object.getID()));
        assertSame(object, identities.get(object.getID(), IdentityStub.class));
        assertNull(identities.get(new ID(99)));
        assertNull(identities.get(object.getID(), String.class));
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override
            public void execute() {
                identities.require(object.getID(), String.class);
            }
        });
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override
            public void execute() {
                identities.register(new IdentityStub(object.getID()));
            }
        });
        assertEquals(42, object.getID().getValue());
    }

    @Test
    void spawnValidatesEveryRegistryBeforeAddingToAnyRegistry() {
        IdentityStub object = new IdentityStub(new ID(7));
        Registry<IdentityStub> compatible = new Registry<>(IdentityStub.class);
        Registry<String> incompatible = new Registry<>(String.class);

        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override
            public void execute() {
                object.spawn(compatible, incompatible);
            }
        });

        assertEquals(0, compatible.size());
        assertEquals(0, incompatible.size());
        object.spawn(compatible);
        assertSame(object, compatible.get(0));
    }

    private static final class IdentityStub implements Identification {
        private final ID id;

        private IdentityStub(ID id) {
            this.id = id;
        }

        @Override
        public ID getID() {
            return id;
        }
    }
}
