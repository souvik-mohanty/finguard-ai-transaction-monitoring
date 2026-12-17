package com.finguard.evidence;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
class EvidenceController {
    record Query(@NotBlank @Size(max=2000) String query, @Min(1) @Max(20) Integer limit,
                 @Pattern(regexp="keyword|vector|hybrid|rerank") String mode, String scope, LocalDate asOf) {}
    private static final String METADATA = "id,title,scope,version,source_url,effective_date,content_hash";
    private final EvidenceService evidence;
    private final JdbcTemplate db;

    EvidenceController(EvidenceService evidence, JdbcTemplate db) { this.evidence = evidence; this.db = db; }

    @PostMapping(value="/documents", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    // Document metadata and PDF bytes arrive as multipart form fields.
    Object ingest(@RequestParam MultipartFile file, @RequestParam @NotBlank @Size(max=200) String title,
                  @RequestParam @NotBlank @Size(max=80) String version,
                  @RequestParam @NotBlank @Size(max=200) String scope,
                  @RequestParam(required=false) @Size(max=1000) String sourceUrl,
                  @RequestParam(required=false) LocalDate effectiveDate) {
        try {
            return Map.of("id", evidence.ingest(title, version, scope, sourceUrl, effectiveDate, file.getBytes()));
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unable to read PDF", ex);
        }
    }

    @PostMapping("/documents/demo")
    Object seed() { return Map.of("id", evidence.seed()); }

    @GetMapping("/documents")
    Object documents() {
        return db.queryForList("select " + METADATA + " from documents order by title, version limit 500");
    }

    @GetMapping("/documents/{id}")
    Object document(@PathVariable UUID id) {
        return db.queryForList("select " + METADATA + " from documents where id=?", id).stream()
            .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found"));
    }

    @GetMapping("/documents/{id}/pdf")
    ResponseEntity<byte[]> pdf(@PathVariable UUID id) {
        byte[] data = db.query("select original_pdf from documents where id=?", rs ->
            rs.next() ? rs.getBytes(1) : null, id);
        if (data == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "PDF not available");
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"evidence.pdf\"").body(data);
    }

    @PostMapping("/rag/search")
    List<EvidenceService.Passage> search(@Valid @RequestBody Query request) {
        // Constrain search with the query, requested mode and scope before asking for passages.
        return evidence.search(request.query(), request.limit() == null ? 5 : request.limit(),
            request.mode() == null ? EvidenceService.DEFAULT_MODE : request.mode(), request.scope(),
            request.asOf() == null ? LocalDate.now(ZoneOffset.UTC) : request.asOf());
    }

    @PostMapping("/rag/ask")
    Object ask(@Valid @RequestBody Query request) {
        var passages = search(request);
        String answer = passages.isEmpty() ? "No indexed evidence was found." : passages.getFirst().content();
        return Map.of("answer", answer, "mode", "EXTRACTIVE", "evidence", passages);
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Exposes document upload, browsing, download and
// evidence search.
//
// How the file fits into FinGuard
// It accepts multipart PDFs and validated search
// requests, delegates ingestion or retrieval, and
// returns stored document metadata, PDF bytes or sourced
// passages.
//
// Why the boundary exists
// Clients need a controlled API for uploading policies
// and searching cited evidence.
//
// Execution and data flow
// The evidence API uploads documents and returns source
// passages for search. Requests are validated at the
// boundary, and results carry document and page context
// for citations.
//
// Design reasoning and trade-offs
// Separate ingestion and search paths let analysts
// retrieve evidence without changing the corpus. The
// extractive answer mode returns a passage with its
// source.
//
// First place to read
// Document metadata and PDF bytes arrive as multipart
// form fields.
//
// Second place to read
// Constrain search with the query, requested mode and
// scope before asking for passages.
//
// Trace the caller and dependencies
// Follow the constructor dependencies to locate the
// boundary between this class and Spring-managed
// collaborators.
//
// Check the contract before editing
// Compare the Java type or method contract with its
// callers, the relevant SQL schema, and the tests before
// changing it.
//
// Verify the behavior
// For a service change, verify both the successful path
// and the first boundary where invalid input, a missing
// record, or an infrastructure failure stops processing.
//
// Before extending the implementation
// Use an existing caller or test as a concrete example.
// Track where each value changes representation, where
// errors surface, and which component owns the resulting
// state.
//


// What this does: Exposes document upload, browsing, download and evidence search.
// How it works: It accepts multipart PDFs and validated search requests, delegates ingestion or retrieval, and returns stored document metadata, PDF bytes or sourced passages.

// Why this file is needed: Clients need a controlled API for uploading policies and searching cited evidence.

// Beginner explanation: This controller accepts policy files and search questions, then returns relevant passages with their source pages.
