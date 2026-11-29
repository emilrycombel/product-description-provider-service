package pl.descgen.core.category;

import org.jspecify.annotations.Nullable;

/**
 * One category as read from a dump file, before paths are computed.
 *
 * @param id       identifier
 * @param parentId parent identifier or null
 * @param name     display name
 * @param leaf     leaf flag from the dump
 */
public record CategoryRecord(String id, @Nullable String parentId, String name, boolean leaf) {
}
