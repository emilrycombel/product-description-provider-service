package pl.descgen.core.port.out;

import java.util.Optional;
import pl.descgen.core.category.CategoryId;

/** Remembers manual category choices per brand + series + product type. */
public interface CategoryMemory {

    Optional<CategoryId> find(String identityKey);

    void remember(String identityKey, CategoryId categoryId);
}
