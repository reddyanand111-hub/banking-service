package com.example.demo.dto;

import jakarta.validation.constraints.Positive;
import lombok.Data;
import lombok.NonNull;

import java.math.BigDecimal;

@Data
public class TransferRequest {
    @NonNull
    private Long fromAccountId;

    @NonNull
    private Long toAccountId;

    @NonNull
    @Positive
    private BigDecimal amount;
}