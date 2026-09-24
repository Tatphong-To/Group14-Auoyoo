package com.itproject.backend.llm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/** doneReason = "length" เมื่อคำตอบถูกตัดเพราะชนเพดาน num_predict */
@JsonIgnoreProperties(ignoreUnknown = true)
public record OllamaChatResponse(OllamaChatMessage message, boolean done,
                                 @JsonProperty("done_reason") String doneReason) {
}
