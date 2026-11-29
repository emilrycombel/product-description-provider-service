package pl.descgen.core.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import pl.descgen.core.common.InvalidInputException;

class LlmValueValidationTest {

    @Test
    void modelParametersAcceptTheirBounds() {
        assertThat(new ModelParameters(0.0, 64, 0).maxRetries()).isZero();
        assertThat(new ModelParameters(2.0, 200_000, 5).temperature()).isEqualTo(2.0);
        assertThat(new ModelParameters(null, null, 1).maxOutputTokens()).isNull();
    }

    @Test
    void modelParametersRejectValuesOutsideTheirBounds() {
        assertThatThrownBy(() -> new ModelParameters(-0.1, null, 1)).isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("temperature");
        assertThatThrownBy(() -> new ModelParameters(2.1, null, 1)).hasMessageContaining("temperature");
        assertThatThrownBy(() -> new ModelParameters(null, 63, 1)).hasMessageContaining("maxOutputTokens");
        assertThatThrownBy(() -> new ModelParameters(null, 200_001, 1)).hasMessageContaining("maxOutputTokens");
        assertThatThrownBy(() -> new ModelParameters(null, null, -1)).hasMessageContaining("maxRetries");
        assertThatThrownBy(() -> new ModelParameters(null, null, 6)).hasMessageContaining("maxRetries");
    }

    @Test
    void endpointsNeedAnHttpUrl() {
        assertThat(endpoint("https://api.example.com/v1").baseUrl().getScheme()).isEqualTo("https");
        assertThatThrownBy(() -> endpoint("ftp://files.example.com/v1")).isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("http or https");
        assertThatThrownBy(() -> endpoint("/relative/v1")).isInstanceOf(InvalidInputException.class);
    }

    private static LlmEndpoint endpoint(String url) {
        return new LlmEndpoint("lm", LlmProvider.OPENAI_COMPATIBLE, URI.create(url), null, Map.of(),
                Duration.ofSeconds(5), 1, 0);
    }
}
