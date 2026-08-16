package com.example.demo.controller;

import com.example.demo.dto.DepositRequest;
import com.example.demo.dto.TransferRequest;
import com.example.demo.dto.WithdrawRequest;
import com.example.demo.entity.Account;
import com.example.demo.entity.Transaction;
import com.example.demo.service.BankingService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/transactions")
public class TransactionController {
    @Autowired
    BankingService bankingService;

    @PostMapping("/deposit/{accountId}")
    public Account deposit(@PathVariable Long accountId, @RequestBody DepositRequest request)
    {
        return bankingService.deposit(accountId, request.getAmount());
    }

    @PostMapping("/withdraw/{accountId}")
    public Account withdraw(@PathVariable Long accountId, @RequestBody WithdrawRequest request)
    {
        return bankingService.withdraw(accountId, request.getAmount());
    }

    @PostMapping("/transferBalance")
    public ResponseEntity<String> transferBalance(@RequestHeader("idempotencyKey") String idempotencyKey, @Valid @RequestBody TransferRequest request)
    {
        String response = bankingService.transferBalance(request, idempotencyKey);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/transactionHistory/{accountId}")
    public List<Transaction> getTransactionHistory(@PathVariable Long accountId)
    {
        return bankingService.getTransactionHistory(accountId);
    }
}