package com.harvester.socialmediaharvester.dto;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** The accounts the owner ticked; none connects nothing. */
public record ConnectAccountsRequest(@NotNull List<@NotBlank String> accountIds) {
}
