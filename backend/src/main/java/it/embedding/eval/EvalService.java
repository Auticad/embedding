package it.embedding.eval;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import it.embedding.config.AppProperties;
import it.embedding.document.DocumentRepository;
import it.embedding.retrieval.RetrievalService;
import it.embedding.retrieval.RetrievalService.Hit;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * Valuta il recupero (non la generazione) su un set di domande con documento atteso.
 * Le domande il cui documento atteso non e' presente nel corpus dell'utente vengono saltate, non contate come errori.
 */
@Service
public class EvalService {

    public record Question(String q, List<String> docs) {
    }

    public record Item(String question, List<String> expected, boolean skipped, Integer rank, String topFile, double topScore) {
    }

    public record Report(int total, int evaluated, int skipped, int k, double hitAt1, double hitAt3, double hitAtK, double mrr,
                         String embeddingModel, List<Item> items) {
    }

    private final RetrievalService retrieval;
    private final DocumentRepository documents;
    private final AppProperties props;
    private final List<Question> questions;

    public EvalService(RetrievalService retrieval, DocumentRepository documents, AppProperties props, JsonMapper mapper) throws IOException {
        this.retrieval = retrieval;
        this.documents = documents;
        this.props = props;
        try (InputStream in = new ClassPathResource("eval/questions.json").getInputStream()) {
            this.questions = mapper.readValue(in, mapper.getTypeFactory().constructCollectionType(List.class, Question.class));
        }
    }

    public Report run(UUID ownerId, int k) {
        List<String> files = documents.listByOwner(ownerId).stream()
                .filter(d -> "READY".equals(d.status())).map(DocumentRepository.Row::filename).toList();
        List<Item> items = new ArrayList<>();
        int evaluated = 0, h1 = 0, h3 = 0, hk = 0;
        double mrr = 0;
        for (Question qu : questions) {
            boolean present = qu.docs().stream().anyMatch(p -> files.stream().anyMatch(f -> f.startsWith(p)));
            if (!present) {
                items.add(new Item(qu.q(), qu.docs(), true, null, null, 0));
                continue;
            }
            List<Hit> hits = retrieval.search(ownerId, qu.q(), k, null);
            Integer rank = null;
            for (int i = 0; i < hits.size() && rank == null; i++) {
                String f = hits.get(i).filename();
                if (qu.docs().stream().anyMatch(f::startsWith)) {
                    rank = i + 1;
                }
            }
            evaluated++;
            if (rank != null) {
                mrr += 1.0 / rank;
                hk++;
                if (rank <= 3) h3++;
                if (rank == 1) h1++;
            }
            items.add(new Item(qu.q(), qu.docs(), false, rank, hits.isEmpty() ? null : hits.get(0).filename(),
                    hits.isEmpty() ? 0 : hits.get(0).score()));
        }
        double n = Math.max(1, evaluated);
        return new Report(questions.size(), evaluated, questions.size() - evaluated, k, h1 / n, h3 / n, hk / n, mrr / n,
                props.ai().embeddingModel(), items);
    }
}
