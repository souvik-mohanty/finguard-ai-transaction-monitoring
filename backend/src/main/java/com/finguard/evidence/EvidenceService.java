package com.finguard.evidence;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class EvidenceService {
    public static final String DEFAULT_MODE = "vector";
    public record Passage(UUID id, UUID documentId, String title, String version, String scope,
                          String sourceUrl, int pageNumber, String content) {}
    private record Chunk(int page, int index, String text) {}
    private record Embedded(Chunk chunk, String vector) {}

    private final JdbcTemplate db;
    private final SemanticModels models;
    private final TransactionTemplate transactions;

    EvidenceService(JdbcTemplate db, SemanticModels models, TransactionTemplate transactions) {
        this.db = db;
        this.models = models;
        this.transactions = transactions;
    }

    UUID ingest(String title, String version, String scope, String sourceUrl, LocalDate effective, byte[] pdf)
            throws IOException {
        if (pdf.length == 0 || pdf.length > 8_000_000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "PDF must be between 1 byte and 8 MB");
        }
        var chunks = new ArrayList<Chunk>();
        // Read page text from the uploaded PDF with PDFBox.
        try (var document = Loader.loadPDF(pdf)) {
            if (document.getNumberOfPages() > 100) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "PDF exceeds 100 pages");
            }
            var stripper = new PDFTextStripper();
            for (int page = 1; page <= document.getNumberOfPages(); page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                chunks.addAll(chunk(page, stripper.getText(document)));
                if (chunks.size() > 600) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "PDF exceeds chunk limit");
                }
            }
        }
        return persist(title, version, scope, sourceUrl, effective, hash(pdf), pdf, chunks);
    }

    UUID seed() {
        String title = "Synthetic transaction monitoring policy";
        var matches = db.queryForList("select id from documents where title=? and version='1'", UUID.class, title);
        if (!matches.isEmpty()) return matches.getFirst();
        String text = """
            Fictional internal policy for the FinGuard demonstration. Large transfers relative to prior
            account activity, rapid sequences of transfers, and connected account activity should be sent
            to an auditor for review. Document the observed amount, timing, account history and available
            relationship evidence. An anomaly score prioritizes review and does not establish fraud.
            Only an authorized auditor can approve, reject, or escalate a case.
            """;
        return persist(title, "1", "Synthetic demo only", null, LocalDate.of(2020, 1, 1),
            hash(text.getBytes(StandardCharsets.UTF_8)), null, chunk(1, text));
    }

    private UUID persist(String title, String version, String scope, String url, LocalDate effective,
                         String hash, byte[] pdf, List<Chunk> chunks) {
        if (chunks.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "PDF has no extractable text");
        var embedded = new ArrayList<Embedded>();
        for (int start = 0; start < chunks.size(); start += 32) {
            var batch = chunks.subList(start, Math.min(start + 32, chunks.size()));
            var vectors = models.embed(batch.stream().map(Chunk::text).toList());
            for (int i = 0; i < batch.size(); i++) {
                embedded.add(new Embedded(batch.get(i), SemanticModels.vector(vectors[i])));
            }
        }
        UUID documentId = UUID.randomUUID();
        return transactions.execute(status -> {
            db.update("""
                insert into documents(id,title,scope,version,source_url,effective_date,content_hash,original_pdf)
                values (?,?,?,?,?,?,?,?)
                """, documentId, title, scope, version, url, effective, hash, pdf);
            for (var item : embedded) {
                db.update("""
                    insert into document_chunks(id,document_id,page_number,chunk_index,content,embedding)
                    values (?,?,?,?,?,cast(? as vector))
                    """, UUID.randomUUID(), documentId, item.chunk().page(), item.chunk().index(),
                    item.chunk().text(), item.vector());
            }
            return documentId;
        });
    }

    public List<Passage> search(String query, int limit, String mode, String scope, LocalDate asOf) {
        var ranked = new LinkedHashMap<Passage, Double>();
        if (!mode.equals("keyword")) {
            String vector = SemanticModels.vector(models.embed(List.of(query))[0]);
            fuse(ranked, candidates("c.embedding <=> cast(? as vector)", vector, scope, asOf, false));
        }
        if (!mode.equals("vector")) {
            fuse(ranked, candidates("-ts_rank_cd(c.terms,websearch_to_tsquery('english',?))",
                query, scope, asOf, true));
        }
        var candidates = ranked.entrySet().stream().sorted(Map.Entry.<Passage, Double>comparingByValue().reversed())
            .limit(20).map(Map.Entry::getKey).toList();
        if (!mode.equals("rerank") || candidates.isEmpty()) return candidates.stream().limit(limit).toList();
        // Use reranking only for the selected candidate passages.
        var scores = models.rerank(query, candidates.stream().map(Passage::content).toList());
        return java.util.stream.IntStream.range(0, scores.length).boxed()
            .sorted(Comparator.<Integer>comparingDouble(i -> scores[i]).reversed())
            .limit(limit).map(candidates::get).toList();
    }

    private List<Passage> candidates(String ordering, String value, String scope, LocalDate asOf, boolean lexical) {
        var parameters = new ArrayList<Object>(Arrays.asList(scope, scope, asOf, asOf));
        if (lexical) parameters.add(value);
        parameters.add(value);
        String match = lexical ? " and c.terms @@ websearch_to_tsquery('english',?)" : "";
        return db.query("""
            select c.id,c.document_id,d.title,d.version,d.scope,d.source_url,c.page_number,c.content
            from document_chunks c join documents d on d.id=c.document_id
            where (cast(? as text) is null or d.scope=?) and d.effective_date<=?
              and not exists (
                select 1 from documents newer where newer.title=d.title and newer.scope=d.scope
                  and newer.effective_date<=?
                  and (newer.effective_date, newer.version) > (d.effective_date, d.version)
              )
            """ + match + " order by " + ordering + ", d.title, d.version, c.page_number, c.chunk_index limit 20",
            (rs, n) -> new Passage(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
                rs.getString(4), rs.getString(5), rs.getString(6), rs.getInt(7), rs.getString(8)),
            parameters.toArray());
    }

    private void fuse(Map<Passage, Double> ranks, List<Passage> hits) {
        for (int i = 0; i < hits.size(); i++) ranks.merge(hits.get(i), 1.0 / (61 + i), Double::sum);
    }

    private List<Chunk> chunk(int page, String source) {
        String normalized = source.replaceAll("\\s+", " ").strip();
        if (normalized.isEmpty()) return List.of();
        String[] words = normalized.split(" ");
        var chunks = new ArrayList<Chunk>();
        for (int start = 0; start < words.length; start += 75) {
            int end = Math.min(start + 95, words.length);
            chunks.add(new Chunk(page, chunks.size(), String.join(" ", Arrays.copyOfRange(words, start, end))));
            if (end == words.length) break;
        }
        return chunks;
    }

    private String hash(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Indexes policies and retrieves page-aware citations.
//
// How the file fits into FinGuard
// It extracts overlapping PDF chunks, embeds and
// persists them with provenance, then filters and ranks
// eligible chunks using lexical search, vector distance,
// reciprocal rank fusion and optional reranking.
//
// Why the boundary exists
// Investigations and auditors need retrievable,
// versioned policy evidence.
//
// Execution and data flow
// Ingestion preserves page provenance and document
// version metadata while chunking text for search.
// Search uses PostgreSQL lexical matching and pgvector
// distance; reciprocal rank fusion combines ranked lists
// before optional cross-encoder reranking.
//
// Design reasoning and trade-offs
// Retrieval must reflect scope and effective date. Keep
// vector dimensions and encoder output compatible, and
// preserve citation references when reindexing a
// document version.
//
// First place to read
// Read page text from the uploaded PDF with PDFBox.
//
// Second place to read
// Use reranking only for the selected candidate
// passages.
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


// What this does: Indexes policies and retrieves page-aware citations.
// How it works: It extracts overlapping PDF chunks, embeds and persists them with provenance, then filters and ranks eligible chunks using lexical search, vector distance, reciprocal rank fusion and optional reranking.

// Why this file is needed: Investigations and auditors need retrievable, versioned policy evidence.

// Beginner explanation: It splits policy PDFs into passages, remembers their page numbers, and searches for relevant text using matching words and model-generated vectors.
