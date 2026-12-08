package pl.descgen.persistence;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.table;

import java.time.OffsetDateTime;
import java.util.UUID;
import org.jooq.DataType;
import org.jooq.Field;
import org.jooq.JSONB;
import org.jooq.Record;
import org.jooq.Table;
import org.jooq.impl.SQLDataType;

/**
 * Typed table and column declarations matching {@code db/migration}. Declared by hand so the
 * build needs no database for code generation; the integration tests check them against the
 * real schema.
 */
final class Db {

    static final DataType<String[]> TEXT_ARRAY = SQLDataType.VARCHAR.array();

    private Db() {
    }

    private static <T> Field<T> col(String tableName, String column, DataType<T> type) {
        return field(name(tableName, column), type);
    }

    /** product. */
    static final class Product {
        static final String N = "product";
        static final Table<Record> T = table(name(N));
        static final Field<String> EXTERNAL_ID = col(N, "external_id", SQLDataType.VARCHAR);
        static final Field<OffsetDateTime> CREATED_AT = col(N, "created_at", SQLDataType.TIMESTAMPWITHTIMEZONE);

        private Product() {
        }
    }

    /** source_bundle. */
    static final class SourceBundle {
        static final String N = "source_bundle";
        static final Table<Record> T = table(name(N));
        static final Field<UUID> ID = col(N, "id", SQLDataType.UUID);
        static final Field<String> EXTERNAL_ID = col(N, "external_id", SQLDataType.VARCHAR);
        static final Field<String> REQUEST_HASH = col(N, "request_hash", SQLDataType.VARCHAR);
        static final Field<JSONB> PAYLOAD = col(N, "payload", SQLDataType.JSONB);
        static final Field<OffsetDateTime> RECEIVED_AT = col(N, "received_at", SQLDataType.TIMESTAMPWITHTIMEZONE);

        private SourceBundle() {
        }
    }

    /** allegro_category. */
    static final class Category {
        static final String N = "allegro_category";
        static final Table<Record> T = table(name(N));
        static final Field<String> ID = col(N, "id", SQLDataType.VARCHAR);
        static final Field<String> PARENT_ID = col(N, "parent_id", SQLDataType.VARCHAR);
        static final Field<String> NAME = col(N, "name", SQLDataType.VARCHAR);
        static final Field<String> PATH = col(N, "path", SQLDataType.VARCHAR);
        static final Field<Boolean> LEAF = col(N, "leaf", SQLDataType.BOOLEAN);
        static final Field<Boolean> RETIRED = col(N, "retired", SQLDataType.BOOLEAN);
        static final Field<OffsetDateTime> IMPORTED_AT = col(N, "imported_at", SQLDataType.TIMESTAMPWITHTIMEZONE);

        private Category() {
        }
    }

    /** category_variant_keys. */
    static final class VariantKeys {
        static final String N = "category_variant_keys";
        static final Table<Record> T = table(name(N));
        static final Field<String> CATEGORY_ID = col(N, "category_id", SQLDataType.VARCHAR);
        static final Field<String[]> KEYS = col(N, "keys", TEXT_ARRAY);

        private VariantKeys() {
        }
    }

    /** category_memory. */
    static final class Memory {
        static final String N = "category_memory";
        static final Table<Record> T = table(name(N));
        static final Field<String> IDENTITY_KEY = col(N, "identity_key", SQLDataType.VARCHAR);
        static final Field<String> CATEGORY_ID = col(N, "category_id", SQLDataType.VARCHAR);
        static final Field<OffsetDateTime> UPDATED_AT = col(N, "updated_at", SQLDataType.TIMESTAMPWITHTIMEZONE);

        private Memory() {
        }
    }

    /** structured_data. */
    static final class Structured {
        static final String N = "structured_data";
        static final Table<Record> T = table(name(N));
        static final Field<UUID> ID = col(N, "id", SQLDataType.UUID);
        static final Field<String> EXTERNAL_ID = col(N, "external_id", SQLDataType.VARCHAR);
        static final Field<Integer> VERSION = col(N, "version", SQLDataType.INTEGER);
        static final Field<UUID> SOURCE_BUNDLE_ID = col(N, "source_bundle_id", SQLDataType.UUID);
        static final Field<String> CATEGORY_ID = col(N, "category_id", SQLDataType.VARCHAR);
        static final Field<JSONB> FACTS = col(N, "facts", SQLDataType.JSONB);
        static final Field<JSONB> CONFLICTS = col(N, "conflicts", SQLDataType.JSONB);
        static final Field<JSONB> IMAGES = col(N, "images", SQLDataType.JSONB);
        static final Field<JSONB> WARNINGS = col(N, "warnings", SQLDataType.JSONB);
        static final Field<JSONB> MODELS = col(N, "models", SQLDataType.JSONB);
        static final Field<String> CONTENT_HASH = col(N, "content_hash", SQLDataType.VARCHAR);
        static final Field<OffsetDateTime> CREATED_AT = col(N, "created_at", SQLDataType.TIMESTAMPWITHTIMEZONE);

        private Structured() {
        }
    }

    /** gallery_url. */
    static final class Gallery {
        static final String N = "gallery_url";
        static final Table<Record> T = table(name(N));
        static final Field<String> EXTERNAL_ID = col(N, "external_id", SQLDataType.VARCHAR);
        static final Field<String> IMAGE_ID = col(N, "image_id", SQLDataType.VARCHAR);
        static final Field<String> URL = col(N, "url", SQLDataType.VARCHAR);

        private Gallery() {
        }
    }

    /** prompt. */
    static final class Prompt {
        static final String N = "prompt";
        static final Table<Record> T = table(name(N));
        static final Field<UUID> ID = col(N, "id", SQLDataType.UUID);
        static final Field<String> NAME = col(N, "name", SQLDataType.VARCHAR);
        static final Field<String> STAGE = col(N, "stage", SQLDataType.VARCHAR);
        static final Field<Boolean> IS_DEFAULT = col(N, "is_default", SQLDataType.BOOLEAN);

        private Prompt() {
        }
    }

    /** prompt_version. */
    static final class PromptVersion {
        static final String N = "prompt_version";
        static final Table<Record> T = table(name(N));
        static final Field<UUID> ID = col(N, "id", SQLDataType.UUID);
        static final Field<UUID> PROMPT_ID = col(N, "prompt_id", SQLDataType.UUID);
        static final Field<Integer> VERSION = col(N, "version", SQLDataType.INTEGER);
        static final Field<String> BODY = col(N, "body", SQLDataType.CLOB);
        static final Field<OffsetDateTime> CREATED_AT = col(N, "created_at", SQLDataType.TIMESTAMPWITHTIMEZONE);

        private PromptVersion() {
        }
    }

    /** category_prompt. */
    static final class CategoryPrompt {
        static final String N = "category_prompt";
        static final Table<Record> T = table(name(N));
        static final Field<String> CATEGORY_ID = col(N, "category_id", SQLDataType.VARCHAR);
        static final Field<UUID> PROMPT_ID = col(N, "prompt_id", SQLDataType.UUID);

        private CategoryPrompt() {
        }
    }

    /** collection_template. */
    static final class Template {
        static final String N = "collection_template";
        static final Table<Record> T = table(name(N));
        static final Field<UUID> ID = col(N, "id", SQLDataType.UUID);
        static final Field<String> FINGERPRINT = col(N, "fingerprint", SQLDataType.VARCHAR);
        static final Field<Integer> VERSION = col(N, "version", SQLDataType.INTEGER);
        static final Field<String> CATEGORY_ID = col(N, "category_id", SQLDataType.VARCHAR);
        static final Field<UUID> PROMPT_VERSION_ID = col(N, "prompt_version_id", SQLDataType.UUID);
        static final Field<String> TITLE_TEMPLATE = col(N, "title_template", SQLDataType.VARCHAR);
        static final Field<JSONB> SECTIONS = col(N, "sections", SQLDataType.JSONB);
        static final Field<JSONB> GPSR = col(N, "gpsr", SQLDataType.JSONB);
        static final Field<String[]> PLACEHOLDER_KEYS = col(N, "placeholder_keys", TEXT_ARRAY);
        static final Field<UUID> SOURCE_DESCRIPTION_ID = col(N, "source_description_id", SQLDataType.UUID);
        static final Field<Boolean> RETIRED = col(N, "retired", SQLDataType.BOOLEAN);
        static final Field<OffsetDateTime> CREATED_AT = col(N, "created_at", SQLDataType.TIMESTAMPWITHTIMEZONE);

        private Template() {
        }
    }

    /** description. */
    static final class Description {
        static final String N = "description";
        static final Table<Record> T = table(name(N));
        static final Field<UUID> ID = col(N, "id", SQLDataType.UUID);
        static final Field<String> EXTERNAL_ID = col(N, "external_id", SQLDataType.VARCHAR);
        static final Field<Integer> VERSION = col(N, "version", SQLDataType.INTEGER);
        static final Field<String> LANGUAGE = col(N, "language", SQLDataType.VARCHAR);
        static final Field<UUID> STRUCTURED_DATA_ID = col(N, "structured_data_id", SQLDataType.UUID);
        static final Field<Integer> STRUCTURED_DATA_VERSION = col(N, "structured_data_version", SQLDataType.INTEGER);
        static final Field<String> STRUCTURED_DATA_HASH = col(N, "structured_data_hash", SQLDataType.VARCHAR);
        static final Field<UUID> PROMPT_VERSION_ID = col(N, "prompt_version_id", SQLDataType.UUID);
        static final Field<String> PROMPT_LABEL = col(N, "prompt_label", SQLDataType.VARCHAR);
        static final Field<UUID> TEMPLATE_ID = col(N, "template_id", SQLDataType.UUID);
        static final Field<String> TITLE = col(N, "title", SQLDataType.VARCHAR);
        static final Field<JSONB> SECTIONS = col(N, "sections", SQLDataType.JSONB);
        static final Field<JSONB> GPSR = col(N, "gpsr", SQLDataType.JSONB);
        static final Field<JSONB> WARNINGS = col(N, "warnings", SQLDataType.JSONB);
        static final Field<JSONB> GENERATION = col(N, "generation", SQLDataType.JSONB);
        static final Field<OffsetDateTime> CREATED_AT = col(N, "created_at", SQLDataType.TIMESTAMPWITHTIMEZONE);

        private Description() {
        }
    }

    /** llm_endpoint. */
    static final class Endpoint {
        static final String N = "llm_endpoint";
        static final Table<Record> T = table(name(N));
        static final Field<String> NAME = col(N, "name", SQLDataType.VARCHAR);
        static final Field<String> PROVIDER = col(N, "provider", SQLDataType.VARCHAR);
        static final Field<String> BASE_URL = col(N, "base_url", SQLDataType.VARCHAR);
        static final Field<byte[]> API_KEY_ENC = col(N, "api_key_enc", SQLDataType.BLOB);
        static final Field<JSONB> EXTRA_HEADERS = col(N, "extra_headers", SQLDataType.JSONB);
        static final Field<Long> TIMEOUT_MS = col(N, "timeout_ms", SQLDataType.BIGINT);
        static final Field<Integer> MAX_CONCURRENCY = col(N, "max_concurrency", SQLDataType.INTEGER);
        static final Field<Integer> VERSION = col(N, "version", SQLDataType.INTEGER);

        private Endpoint() {
        }
    }

    /** llm_model. */
    static final class Model {
        static final String N = "llm_model";
        static final Table<Record> T = table(name(N));
        static final Field<String> NAME = col(N, "name", SQLDataType.VARCHAR);
        static final Field<String> ENDPOINT_NAME = col(N, "endpoint_name", SQLDataType.VARCHAR);
        static final Field<String> REMOTE_MODEL_ID = col(N, "remote_model_id", SQLDataType.VARCHAR);
        static final Field<JSONB> PARAMS = col(N, "params", SQLDataType.JSONB);
        static final Field<String[]> CAPABILITIES = col(N, "capabilities", TEXT_ARRAY);
        static final Field<Integer> VERSION = col(N, "version", SQLDataType.INTEGER);

        private Model() {
        }
    }

    /** llm_stage_default. */
    static final class StageDefault {
        static final String N = "llm_stage_default";
        static final Table<Record> T = table(name(N));
        static final Field<String> STAGE = col(N, "stage", SQLDataType.VARCHAR);
        static final Field<String> MODEL_NAME = col(N, "model_name", SQLDataType.VARCHAR);

        private StageDefault() {
        }
    }

    /** offer_version. */
    static final class OfferVersion {
        static final String N = "offer_version";
        static final Table<Record> T = table(name(N));
        static final Field<UUID> ID = col(N, "id", SQLDataType.UUID);
        static final Field<String> OFFER_ID = col(N, "offer_id", SQLDataType.VARCHAR);
        static final Field<Integer> VERSION = col(N, "version", SQLDataType.INTEGER);
        static final Field<String> CONTENT_HASH = col(N, "content_hash", SQLDataType.VARCHAR);
        static final Field<String> TITLE = col(N, "title", SQLDataType.VARCHAR);
        static final Field<JSONB> CONTENT = col(N, "content", SQLDataType.JSONB);
        static final Field<JSONB> MODELS = col(N, "models", SQLDataType.JSONB);
        static final Field<Boolean> FORCED = col(N, "forced", SQLDataType.BOOLEAN);
        static final Field<OffsetDateTime> CREATED_AT = col(N, "created_at", SQLDataType.TIMESTAMPWITHTIMEZONE);
        static final Field<UUID> AUDIT_JOB_ID = col(N, "audit_job_id", SQLDataType.UUID);
        static final Field<UUID> OPTIMIZATION_JOB_ID = col(N, "optimization_job_id", SQLDataType.UUID);
        static final Field<JSONB> AUDIT = col(N, "audit", SQLDataType.JSONB);
        static final Field<JSONB> OPTIMIZATION = col(N, "optimization", SQLDataType.JSONB);

        private OfferVersion() {
        }
    }

    /** offer_image. */
    static final class OfferImage {
        static final String N = "offer_image";
        static final Table<Record> T = table(name(N));
        static final Field<String> SHA256 = col(N, "sha256", SQLDataType.VARCHAR);
        static final Field<String> MEDIA_TYPE = col(N, "media_type", SQLDataType.VARCHAR);
        static final Field<byte[]> BYTES = col(N, "bytes", SQLDataType.BLOB);

        private OfferImage() {
        }
    }

    /** job. */
    static final class Job {
        static final String N = "job";
        static final Table<Record> T = table(name(N));
        static final Field<UUID> ID = col(N, "id", SQLDataType.UUID);
        static final Field<String> TYPE = col(N, "type", SQLDataType.VARCHAR);
        static final Field<String> EXTERNAL_ID = col(N, "external_id", SQLDataType.VARCHAR);
        static final Field<String> REQUEST_HASH = col(N, "request_hash", SQLDataType.VARCHAR);
        static final Field<String> STATUS = col(N, "status", SQLDataType.VARCHAR);
        static final Field<JSONB> REQUEST = col(N, "request", SQLDataType.JSONB);
        static final Field<String> RESULT_REF = col(N, "result_ref", SQLDataType.VARCHAR);
        static final Field<JSONB> ERROR = col(N, "error", SQLDataType.JSONB);
        static final Field<Integer> ATTEMPTS = col(N, "attempts", SQLDataType.INTEGER);
        static final Field<OffsetDateTime> RUN_AFTER = col(N, "run_after", SQLDataType.TIMESTAMPWITHTIMEZONE);
        static final Field<OffsetDateTime> STARTED_AT = col(N, "started_at", SQLDataType.TIMESTAMPWITHTIMEZONE);
        static final Field<OffsetDateTime> CREATED_AT = col(N, "created_at", SQLDataType.TIMESTAMPWITHTIMEZONE);
        static final Field<OffsetDateTime> FINISHED_AT = col(N, "finished_at", SQLDataType.TIMESTAMPWITHTIMEZONE);

        private Job() {
        }
    }
}
