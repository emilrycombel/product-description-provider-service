package pl.descgen.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import pl.descgen.core.description.DescriptionItem;
import pl.descgen.core.description.DescriptionSection;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ModelSelection;
import pl.descgen.core.template.TemplateMode;
import pl.descgen.core.testing.CoreWorld;

class PersistenceUnitTest {

    private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);

    @Test
    void cipherRoundTripsAndUsesFreshIvs() {
        AesGcmSecretCipher cipher = new AesGcmSecretCipher(KEY);

        byte[] a = cipher.encrypt("sk-secret");
        byte[] b = cipher.encrypt("sk-secret");

        assertThat(a).isNotEqualTo(b);
        assertThat(cipher.decrypt(a)).isEqualTo("sk-secret");
        assertThatThrownBy(() -> cipher.decrypt(new byte[3])).hasMessageContaining("too short");
        a[a.length - 1] ^= 1;
        assertThatThrownBy(() -> cipher.decrypt(a)).hasMessageContaining("encryption key");
        assertThatThrownBy(() -> new AesGcmSecretCipher(Base64.getEncoder().encodeToString(new byte[16])))
                .hasMessageContaining("32 bytes");
    }

    @Test
    void detectsUniqueViolationsThroughWrappers() {
        RuntimeException wrapped = new RuntimeException(new IllegalStateException(new SQLException("dup", "23505")));

        assertThat(Sql.isUniqueViolation(wrapped)).isTrue();
        assertThat(Sql.isUniqueViolation(new RuntimeException(new SQLException("x", "23503")))).isFalse();
        assertThat(Sql.instantOrNull(null)).isNull();
        assertThat(Sql.tsOrNull(null)).isNull();
        Instant now = Instant.parse("2026-11-29T10:00:00Z");
        assertThat(Sql.instantOrNull(Sql.tsOrNull(now))).isEqualTo(now);
    }

    @Test
    void jsonRoundTripsSealedTypesAndRecords() {
        PersistenceJson json = new PersistenceJson();
        List<DescriptionSection> sections = CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457").sections();
        DescriptionSection withImage = sections.get(2).withItems(List.of(new DescriptionItem.Text("<p>a</p>"),
                new DescriptionItem.Image("img-1")));
        JobRequest request = new JobRequest.GenerateDescription(2, "pl-PL", ModelSelection.of(LlmStage.POLISH, "p"),
                true, TemplateMode.FORCE_NEW);

        assertThat(json.readList(json.write(List.of(withImage)), DescriptionSection.class)).containsExactly(withImage);
        assertThat(json.read(json.write(request), JobRequest.class)).isEqualTo(request);
        assertThat(json.read(json.write(CoreWorld.gpsr()), pl.descgen.core.description.Gpsr.class))
                .isEqualTo(CoreWorld.gpsr());
        assertThat(json.readStringMap(json.write(Map.of("a", "b")))).containsEntry("a", "b");
        assertThat(json.write(withImage).data()).contains("\"kind\":\"IMAGE\"");
        for (JobRequest offerStep : List.of(new JobRequest.AuditOffer(3), new JobRequest.OptimizeOffer(3))) {
            assertThat(json.read(json.write(offerStep), JobRequest.class)).isEqualTo(offerStep);
        }
    }
}
