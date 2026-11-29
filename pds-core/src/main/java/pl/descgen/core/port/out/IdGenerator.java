package pl.descgen.core.port.out;

import java.util.UUID;

/** Identifier source, replaceable in tests. */
public interface IdGenerator {

    UUID newId();

    static IdGenerator random() {
        return UUID::randomUUID;
    }
}
