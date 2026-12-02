package pl.descgen.core.category;

import org.jspecify.annotations.Nullable;

/**
 * One category as read from a dump file, before paths are computed.
 *
 * @param id       identifier
 * @param parentId parent identifier or null
 * @param name     display name
 * @param leaf     leaf flag from the dump
 * @param retired  retired flag, set in dumps exported by this service; false in Allegro dumps
 */
public record CategoryRecord(String id, @Nullable String parentId, String name, boolean leaf, boolean retired) {

    /** An active category, as in an Allegro dump. */
    public CategoryRecord(String id, @Nullable String parentId, String name, boolean leaf) {
        this(id, parentId, name, leaf, false);
    }
}
