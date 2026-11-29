package pl.descgen.core.port.in;

import pl.descgen.core.common.ExternalId;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobTicket;

/** Description generation and reads. */
public interface DescriptionUseCases {

    JobTicket submit(ExternalId externalId, JobRequest.GenerateDescription request);

    DescriptionView latest(ExternalId externalId);

    DescriptionView version(ExternalId externalId, int version);
}
