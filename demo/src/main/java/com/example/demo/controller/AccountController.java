package com.example.demo.controller;

import com.example.demo.dto.AccountRequest;
import com.example.demo.entity.Account;
import com.example.demo.service.BankingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/accounts")
public class AccountController
{
    @Autowired
    BankingService bankingService;

    @PostMapping("/createAccount")
    public ResponseEntity<Account> createAccount(@RequestHeader("idempotencyKey") String idempotencyKey, @RequestBody AccountRequest request)
    {
        Account account = bankingService.createAccount(request.getAccountHolder(), idempotencyKey);
        return ResponseEntity.ok(account);
    }

    @GetMapping("/accountDetails/{accountId}")
    public Account getAccountDetails(@PathVariable Long accountId)
    {
        return bankingService.getAccountDetails(accountId);
    }
}