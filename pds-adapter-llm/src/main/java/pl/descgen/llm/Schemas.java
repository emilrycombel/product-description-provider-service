package pl.descgen.llm;

import dev.langchain4j.model.chat.request.json.JsonArraySchema;
import dev.langchain4j.model.chat.request.json.JsonEnumSchema;
import dev.langchain4j.model.chat.request.json.JsonNumberSchema;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import dev.langchain4j.model.chat.request.json.JsonSchema;
import dev.langchain4j.model.chat.request.json.JsonSchemaElement;
import dev.langchain4j.model.chat.request.json.JsonStringSchema;
import java.util.Arrays;
import java.util.List;
import pl.descgen.core.description.Gpsr;
import pl.descgen.core.description.SectionKind;
import pl.descgen.core.product.FactSubject;
import pl.descgen.core.product.ImageRole;

/**
 * JSON schemas sent as {@code response_format}. They are deliberately lenient (few required
 * fields, no strict mode) so llama.cpp grammars and LM Studio accept them; the parser and the
 * core validator enforce the real rules.
 */
final class Schemas {

    private Schemas() {
    }

    private static JsonSchemaElement string() {
        return JsonStringSchema.builder().build();
    }

    private static JsonSchemaElement strings() {
        return JsonArraySchema.builder().items(string()).build();
    }

    private static JsonSchemaElement number() {
        return JsonNumberSchema.builder().build();
    }

    private static JsonSchemaElement enumOf(Enum<?>... values) {
        return JsonEnumSchema.builder().enumValues(Arrays.stream(values).map(Enum::name).toList()).build();
    }

    private static JsonSchema named(String name, JsonObjectSchema root) {
        return JsonSchema.builder().name(name).rootElement(root).build();
    }

    static JsonSchema identity() {
        return named("product_identity", JsonObjectSchema.builder()
                .addProperty("productType", string())
                .addProperty("brand", string())
                .addProperty("series", string())
                .addProperty("categoryKeywordsPl", strings())
                .required("productType")
                .build());
    }

    private static JsonObjectSchema fact(boolean withSubject) {
        JsonObjectSchema.Builder builder = JsonObjectSchema.builder()
                .addProperty("key", string())
                .addProperty("value", string())
                .addProperty("unit", string())
                .addProperty("confidence", number())
                .addProperty("snippet", string());
        if (withSubject) {
            builder.addProperty("subject", enumOf(FactSubject.values()));
            return builder.required("key", "value", "subject").build();
        }
        return builder.required("key", "value").build();
    }

    static JsonSchema textFacts() {
        return named("text_facts", JsonObjectSchema.builder()
                .addProperty("language", string())
                .addProperty("facts", JsonArraySchema.builder().items(fact(true)).build())
                .required("facts")
                .build());
    }

    static JsonSchema imageReading() {
        return named("image_reading", JsonObjectSchema.builder()
                .addProperty("role", enumOf(ImageRole.values()))
                .addProperty("depicts", strings())
                .addProperty("facts", JsonArraySchema.builder().items(fact(true)).build())
                .required("role", "facts")
                .build());
    }

    static JsonSchema categoryChoice() {
        return named("category_choice", JsonObjectSchema.builder()
                .addProperty("categoryId", string())
                .addProperty("confidence", number())
                .addProperty("reason", string())
                .required("categoryId", "confidence", "reason")
                .build());
    }

    static JsonSchema polish() {
        return named("polished_texts", JsonObjectSchema.builder()
                .addProperty("texts", strings())
                .required("texts")
                .build());
    }

    static JsonSchema description() {
        JsonObjectSchema item = JsonObjectSchema.builder()
                .addProperty("type", JsonEnumSchema.builder().enumValues(List.of("TEXT", "IMAGE")).build())
                .addProperty("content", string())
                .addProperty("image_id", string())
                .required("type")
                .build();
        JsonObjectSchema section = JsonObjectSchema.builder()
                .addProperty("items", JsonArraySchema.builder().items(item).build())
                .required("items")
                .build();
        JsonObjectSchema meta = JsonObjectSchema.builder()
                .addProperty("section_key", string())
                .addProperty("kind", enumOf(SectionKind.values()))
                .addProperty("feature_key", string())
                .addProperty("source_facts", strings())
                .required("section_key", "kind")
                .build();
        JsonObjectSchema party = JsonObjectSchema.builder()
                .addProperty("name", string())
                .addProperty("address", string())
                .addProperty("contact", string())
                .required("name")
                .build();
        JsonObjectSchema gpsr = JsonObjectSchema.builder()
                .addProperty("confirmed_warnings", strings())
                .addProperty("suggested_precautions", strings())
                .addProperty("safety_information_pl", string())
                .addProperty("manufacturer", party)
                .addProperty("responsible_person_eu", party)
                .addProperty("verification_status", enumOf(Gpsr.VerificationStatus.values()))
                .required("safety_information_pl", "verification_status")
                .build();
        return named("allegro_description", JsonObjectSchema.builder()
                .addProperty("title", string())
                .addProperty("title_length",
                        dev.langchain4j.model.chat.request.json.JsonIntegerSchema.builder().build())
                .addProperty("description", JsonObjectSchema.builder()
                        .addProperty("sections", JsonArraySchema.builder().items(section).build())
                        .required("sections")
                        .build())
                .addProperty("section_meta", JsonArraySchema.builder().items(meta).build())
                .addProperty("gpsr", gpsr)
                .addProperty("validation_warnings", strings())
                .required("title", "description", "section_meta", "gpsr", "validation_warnings")
                .build());
    }
}
