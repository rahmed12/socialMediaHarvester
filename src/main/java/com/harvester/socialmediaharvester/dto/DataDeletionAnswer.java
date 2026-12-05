package com.harvester.socialmediaharvester.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * What Meta's Data Deletion Request callback must answer: where the person can follow the deletion, and the code
 * that identifies it.
 */
public record DataDeletionAnswer(String url, @JsonProperty("confirmation_code") String confirmationCode) {
}
