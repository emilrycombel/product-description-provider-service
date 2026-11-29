package pl.descgen.core.port.out;

import java.io.InputStream;
import java.util.List;
import pl.descgen.core.category.CategoryRecord;

/** Parses an Allegro category dump (JSON array or one object per line). */
public interface CategoryDumpReader {

    List<CategoryRecord> read(InputStream in);
}
