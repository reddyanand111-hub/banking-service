package com.example.demo.service;

import com.example.demo.dto.TransferRequest;
import com.example.demo.entity.Account;
import com.example.demo.entity.IdempotencyRecord;
import com.example.demo.entity.Transaction;
import com.example.demo.entity.TransactionType;
import com.example.demo.exception.CustomExceptionHandler;
import com.example.demo.repository.AccountRepository;
import com.example.demo.repository.IdempotencyRecordRepository;
import com.example.demo.repository.TransactionRepository;
import com.example.demo.util.Constant;
import org.apache.commons.codec.digest.DigestUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
@Transactional
public class BankingService
{
    @Autowired
    AccountRepository accountRepository;

    @Autowired
    TransactionRepository transactionRepository;

    @Autowired
    IdempotencyRecordRepository idempotencyRecordRepository;

    private final ObjectMapper objectMapper;

    public BankingService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Transactional
    public Account deposit(Long accountId, BigDecimal amount) {
        validateAccountId(accountId);
        validateAmount(amount);
        try {
            Account account = getAccountDetails(accountId);
            account.setBalance(account.getBalance().add(amount));
            saveTransaction(accountId, TransactionType.DEPOSIT, amount, Constant.DEPOSIT);
            Account savedAccount = accountRepository.save(account);
            return savedAccount;
        } catch (Exception ex) {
            throw new CustomExceptionHandler("Deposit could not be completed. Please retry.");
        }
    }

    @Transactional
    public Account withdraw(Long accountId, BigDecimal amount) {
        validateAccountId(accountId);
        validateAmount(amount);
        try {
            Account account = getAccountDetails(accountId);
            Optional.of(account)
                    .filter(a -> a.getBalance().compareTo(amount) >= 0)
                    .orElseThrow(() -> new CustomExceptionHandler("Insufficient Balance"));
            account.setBalance(account.getBalance().subtract(amount));
            saveTransaction(accountId, TransactionType.WITHDRAWAL, amount, Constant.WITHDRAWAL);
            Account savedAccount = accountRepository.save(account);
            return savedAccount;
        } catch (Exception ex) {
            throw new CustomExceptionHandler("Withdrawal could not be completed. Please retry.");
        }
    }

    public List<Transaction> getTransactionHistory(Long accountId) {
        getAccountDetails(accountId);
        List<Transaction> transactionHistory = transactionRepository.findByAccountIdOrderByTimestampDesc(accountId);
        return transactionHistory;
    }

    public Account getAccountDetails(Long accountId) {
        return accountRepository.findById(accountId).orElseThrow(() -> new CustomExceptionHandler("AccountId Not Found"));
    }

    public void validateAmount(BigDecimal amount) {
        Optional.ofNullable(amount)
                .filter(a -> a.compareTo(BigDecimal.ZERO) > 0)
                .orElseThrow(() ->
                        new CustomExceptionHandler("Amount must be greater than zero"));
    }

    public void saveTransaction(Long accountId, TransactionType transactionType, BigDecimal amount, String description) {
        Transaction transaction = Transaction.builder()
                .accountId(accountId)
                .type(transactionType)
                .amount(amount)
                .description(description)
                .timestamp(LocalDateTime.now())
                .build();
        transactionRepository.save(transaction);
    }

    private void validateAccountIds(TransferRequest transferRequest) {
        validateAccountId(transferRequest.getFromAccountId());

        validateAccountId(transferRequest.getToAccountId());

        Optional.ofNullable(transferRequest.getFromAccountId())
                .orElseThrow(() -> new CustomExceptionHandler(
                        "From account ID cannot be null"));

        Optional.ofNullable(transferRequest.getToAccountId())
                .orElseThrow(() -> new CustomExceptionHandler(
                        "To account ID cannot be null"));

        if (transferRequest.getFromAccountId().equals(
                transferRequest.getToAccountId())) {
            throw new CustomExceptionHandler(
                    "From and To account IDs must be different"
            );
        }
    }

    public Account validateAccountId(Long accountId) {
        return accountRepository.findById(accountId).orElseThrow(() -> new CustomExceptionHandler("AccountId Not Found"));
    }

    @Transactional
    public Account createAccount(String holderName, String idempotencyKey)
    {
        String validatedKey = validateIdempotencyKey(idempotencyKey);
        String validatedName = validateHolderName(holderName);
        String requestHash = createRequestHash(validatedName);

        Optional<IdempotencyRecord> existingRecord = idempotencyRecordRepository.findByIdempotencyKey(validatedKey);

        if (existingRecord.isPresent()) {
            return getPreviousResponse(existingRecord.get(), requestHash);
        }

        if (accountRepository.existsByAccountHolderIgnoreCase(validatedName)) {
            throw new CustomExceptionHandler("Account holder already exists: " + validatedName);
        }

        try {
            IdempotencyRecord idempotencyRecord = new IdempotencyRecord();
            idempotencyRecord.setIdempotencyKey(validatedKey);
            idempotencyRecord.setRequestHash(requestHash);
            idempotencyRecord.setResponseMessage("Account Created");
            idempotencyRecord.setStatus(IdempotencyRecord.Status.IN_PROGRESS);
            idempotencyRecord.setCreatedAt(LocalDateTime.now());
            idempotencyRecordRepository.saveAndFlush(idempotencyRecord);

            Account account = Account.builder()
                    .accountHolder(validatedName)
                    .balance(BigDecimal.ZERO)
                    .build();

            Account savedAccount = accountRepository.saveAndFlush(account);
            idempotencyRecord.setResponseBody(objectMapper.writeValueAsString(savedAccount));
            idempotencyRecord.setStatus(IdempotencyRecord.Status.COMPLETED);
            idempotencyRecordRepository.save(idempotencyRecord);
            return savedAccount;
        } catch (DataIntegrityViolationException ex) {
            throw new CustomExceptionHandler("Request is already being processed. Retry using the same Idempotency-Key.");
        } catch (CustomExceptionHandler ex) {
            throw ex;
        } catch (Exception ex) {
            throw new CustomExceptionHandler("Unable to create account");
        }
    }

    private String validateHolderName(String holderName) {
        return Optional.ofNullable(holderName)
                .map(String::trim)
                .filter(name -> name.matches("^(?={3,50}$)(?=.*[A-Za-z])[A-Za-z .,]+$"))
                .orElseThrow(() -> new CustomExceptionHandler("Invalid account holder name"));
    }

    private String createRequestHash(String holderName) {
        return DigestUtils.sha256Hex(holderName);
    }

    private Account getPreviousResponse(IdempotencyRecord record, String requestHash)
    {
        if (!record.getRequestHash().equals(requestHash)) {
            throw new CustomExceptionHandler("Idempotency-Key was used with different account details");
        }

        if (record.getStatus() != IdempotencyRecord.Status.COMPLETED) {
            throw new CustomExceptionHandler("Account creation is in progress. Retry using the same key");
        }

        try {
            return objectMapper.readValue(record.getResponseBody(), Account.class);
        } catch (Exception ex) {
            throw new CustomExceptionHandler("Unable to read stored idempotent response");
        }
    }

    private String validateIdempotencyKey(String idempotencyKey) {
        return Optional.ofNullable(idempotencyKey)
                .map(String::trim)
                .filter(key -> !key.isEmpty())
                .orElseThrow(() -> new CustomExceptionHandler("Idempotency-Key header is required"));
    }

    @Transactional
    public String transferBalance(TransferRequest transferRequest, String idempotencyKey) {
        idempotencyKey = validateIdempotencyKey(idempotencyKey);

        String requestPayload = createRequestPayload(transferRequest);

        Optional<IdempotencyRecord> existing = idempotencyRecordRepository.findByIdempotencyKey(idempotencyKey);

        if (existing.isPresent()) {
            return processExistingRecord(existing.get(), requestPayload);
        }

        IdempotencyRecord idempotencyRecord = new IdempotencyRecord();
        idempotencyRecord.setIdempotencyKey(idempotencyKey);
        idempotencyRecord.setRequestHash(requestPayload);
        idempotencyRecord.setStatus(IdempotencyRecord.Status.IN_PROGRESS);
        idempotencyRecord.setResponseMessage("");
        idempotencyRecord.setCreatedAt(LocalDateTime.now());

        try {
            idempotencyRecordRepository.saveAndFlush(idempotencyRecord);
            executeTransfer(transferRequest);
            idempotencyRecord.setStatus(IdempotencyRecord.Status.COMPLETED);
            idempotencyRecord.setResponseMessage("Transfer Successful");
            idempotencyRecord.setCompletedAt(LocalDateTime.now());
            idempotencyRecordRepository.save(idempotencyRecord);
            String response = idempotencyRecord.getResponseMessage();
            return response;
        } catch (DataIntegrityViolationException ex) {
            throw new CustomExceptionHandler("Transfer is being processed. Retry using the same key.");
        } catch (CustomExceptionHandler ex) {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            throw ex;
        } catch (Exception ex) {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            throw new CustomExceptionHandler("Transfer balance could not be completed. Please retry.");
        }
    }

    private void executeTransfer(TransferRequest transferRequest)
    {
        validateAmount(transferRequest.getAmount());
        validateAccountIds(transferRequest);

        Long firstId = Math.min(transferRequest.getFromAccountId(), transferRequest.getToAccountId());
        Long secondId = Math.max(transferRequest.getFromAccountId(), transferRequest.getToAccountId());

        Account firstAccount = getAccountDetails(firstId);
        Account secondAccount = getAccountDetails(secondId);

        Account fromAccount = firstAccount.getId().equals(transferRequest.getFromAccountId()) ? firstAccount : secondAccount;
        Account toAccount = firstAccount.getId().equals(transferRequest.getToAccountId()) ? firstAccount : secondAccount;

        if (fromAccount.getBalance().compareTo(transferRequest.getAmount()) < 0) {
            throw new CustomExceptionHandler("Insufficient balance");
        }

        fromAccount.setBalance(fromAccount.getBalance().subtract(transferRequest.getAmount()));
        toAccount.setBalance(toAccount.getBalance().add(transferRequest.getAmount()));

        accountRepository.save(fromAccount);
        accountRepository.save(toAccount);

        saveTransaction(fromAccount.getId(), TransactionType.TRANSFER_OUT, transferRequest.getAmount(), "Transferred to account " + toAccount.getId());
        saveTransaction(toAccount.getId(), TransactionType.TRANSFER_IN, transferRequest.getAmount(), "Received from account " + fromAccount.getId());
    }

    private String createRequestPayload(TransferRequest request)
    {
        String payload = request.getFromAccountId() + ":" + request.getToAccountId() + ":" + request.getAmount();
        String result = DigestUtils.sha256Hex(payload);
        return result;
    }

    private String processExistingRecord(IdempotencyRecord idempotencyRecord, String requestPayload)
    {
        if (!idempotencyRecord.getRequestHash().equals(requestPayload)) {
            throw new CustomExceptionHandler("Idempotency-Key was already used for a different transfer.");
        }

        if (idempotencyRecord.getStatus() == IdempotencyRecord.Status.COMPLETED) {
            return idempotencyRecord.getResponseMessage();
        }

        if (idempotencyRecord.getStatus() == IdempotencyRecord.Status.IN_PROGRESS) {
            throw new CustomExceptionHandler("Transfer is already being processed. Retry shortly.");
        }

        throw new CustomExceptionHandler("The previous transfer failed. Please use a new Idempotency-Key.");
    }

}