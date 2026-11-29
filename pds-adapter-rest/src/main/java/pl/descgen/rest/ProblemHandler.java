package pl.descgen.rest;

import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.DomainException;
import pl.descgen.core.common.NotFoundException;
import pl.descgen.core.description.AllegroDescriptionRenderer;
import pl.descgen.core.llm.ModelConfigurationException;

/** RFC 9457 problem responses with the domain's stable {@code code}. */
@RestControllerAdvice(basePackages = "pl.descgen.rest")
public class ProblemHandler {

    private static final Set<String> CONFLICT_CODES = Set.of("NEEDS_CATEGORY");

    @ExceptionHandler(DomainException.class)
    ProblemDetail domain(DomainException e) {
        HttpStatus status = statusOf(e);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, String.valueOf(e.getMessage()));
        problem.setTitle(e.code());
        problem.setProperty("code", e.code());
        if (!e.details().isEmpty()) {
            problem.setProperty("details", e.details());
        }
        if (e instanceof ConflictException conflict) {
            conflict.relatedId().ifPresent(id -> problem.setProperty("relatedId", id));
        }
        return problem;
    }

    static HttpStatus statusOf(DomainException e) {
        if (e instanceof NotFoundException) {
            return HttpStatus.NOT_FOUND;
        }
        if (e instanceof ConflictException || e instanceof AllegroDescriptionRenderer.MissingGalleryUrlException
                || CONFLICT_CODES.contains(e.code())) {
            return HttpStatus.CONFLICT;
        }
        if (e instanceof ModelConfigurationException) {
            return HttpStatus.UNPROCESSABLE_CONTENT;
        }
        return HttpStatus.BAD_REQUEST;
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
        MissingServletRequestParameterException.class, IllegalArgumentException.class, NullPointerException.class})
    ProblemDetail badRequest(Exception e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "malformed request: " + e.getClass().getSimpleName());
        problem.setTitle("INVALID_INPUT");
        problem.setProperty("code", "INVALID_INPUT");
        return problem;
    }
}
