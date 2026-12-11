package it.embedding.document.parse;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import it.embedding.common.ApiException;
import it.embedding.document.parse.ParsedDocument.ParsedSection;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

/** Estrae il testo da PDF, DOCX e HTML. Il tipo si decide dal contenuto, non solo dall'estensione. */
@Component
public class DocumentParser {

    /** Riconosce il tipo dai primi byte (magic number) e dall'estensione. */
    public DocType sniff(Path file, String filename) throws IOException {
        byte[] head = new byte[2048];
        int n;
        try (InputStream in = Files.newInputStream(file)) {
            n = in.read(head);
        }
        if (n < 4) {
            throw ApiException.badRequest("File vuoto o troppo piccolo");
        }
        String name = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        if (head[0] == '%' && head[1] == 'P' && head[2] == 'D' && head[3] == 'F') {
            return DocType.PDF;
        }
        if (head[0] == 'P' && head[1] == 'K' && head[2] == 3 && head[3] == 4 && name.endsWith(".docx")) {
            return DocType.DOCX;
        }
        if (name.endsWith(".html") || name.endsWith(".htm")) {
            for (int i = 0; i < n; i++) {
                if (head[i] == 0) {
                    throw ApiException.badRequest("Il file non e' un HTML di testo");
                }
            }
            return DocType.HTML;
        }
        throw ApiException.badRequest("Formato non supportato: sono ammessi PDF, DOCX e HTML");
    }

    public ParsedDocument parse(Path file, DocType type) {
        try {
            ParsedDocument doc = switch (type) {
                case PDF -> parsePdf(file);
                case DOCX -> parseDocx(file);
                case HTML -> parseHtml(file);
            };
            if (doc.sections().isEmpty()) {
                throw ApiException.badRequest(type == DocType.PDF
                        ? "Il PDF non contiene testo selezionabile (scansione?): l'OCR non e' supportato"
                        : "Il documento non contiene testo");
            }
            return doc;
        } catch (IOException e) {
            throw ApiException.badRequest("Impossibile leggere il file: " + e.getMessage());
        }
    }

    private ParsedDocument parsePdf(Path file) throws IOException {
        List<ParsedSection> sections = new ArrayList<>();
        try (PDDocument pdf = Loader.loadPDF(file.toFile())) {
            int pages = pdf.getNumberOfPages();
            PDFTextStripper stripper = new PDFTextStripper();
            for (int p = 1; p <= pages; p++) {
                stripper.setStartPage(p);
                stripper.setEndPage(p);
                String text = clean(stripper.getText(pdf));
                if (!text.isBlank()) {
                    sections.add(new ParsedSection(null, p, text));
                }
            }
            return new ParsedDocument(DocType.PDF, pages, sections);
        }
    }

    private ParsedDocument parseDocx(Path file) throws IOException {
        List<ParsedSection> sections = new ArrayList<>();
        try (InputStream in = Files.newInputStream(file); XWPFDocument doc = new XWPFDocument(in)) {
            String title = null;
            StringBuilder body = new StringBuilder();
            for (IBodyElement el : doc.getBodyElements()) {
                if (el instanceof XWPFParagraph p) {
                    String text = p.getText() == null ? "" : p.getText().strip();
                    if (text.isEmpty()) {
                        continue;
                    }
                    if (isHeading(p)) {
                        flush(sections, title, null, body);
                        title = text;
                    } else {
                        body.append(text).append('\n');
                    }
                } else if (el instanceof XWPFTable t) {
                    for (XWPFTableRow row : t.getRows()) {
                        List<String> cells = new ArrayList<>();
                        for (XWPFTableCell c : row.getTableCells()) {
                            cells.add(c.getText().strip().replace('\n', ' '));
                        }
                        String line = String.join(" | ", cells).strip();
                        if (!line.replace("|", "").isBlank()) {
                            body.append(line).append('\n');
                        }
                    }
                }
            }
            flush(sections, title, null, body);
        }
        return new ParsedDocument(DocType.DOCX, null, sections);
    }

    private static boolean isHeading(XWPFParagraph p) {
        String style = p.getStyle();
        if (style == null) {
            return false;
        }
        String s = style.toLowerCase(Locale.ROOT);
        return s.startsWith("heading") || s.startsWith("titolo") || s.equals("title");
    }

    private ParsedDocument parseHtml(Path file) throws IOException {
        Document html = Jsoup.parse(file.toFile(), StandardCharsets.UTF_8.name());
        html.select("script,style,noscript,nav,footer,header,form,svg").remove();
        Element root = html.body() != null ? html.body() : html;
        List<ParsedSection> sections = new ArrayList<>();
        String title = html.title().isBlank() ? null : html.title().strip();
        StringBuilder body = new StringBuilder();
        for (Element el : root.select("h1,h2,h3,p,li,pre,blockquote,td,th")) {
            String text = el.text().strip();
            if (text.isEmpty()) {
                continue;
            }
            if (el.tagName().matches("h[1-3]")) {
                flush(sections, title, null, body);
                title = text;
            } else {
                body.append(text).append('\n');
            }
        }
        flush(sections, title, null, body);
        return new ParsedDocument(DocType.HTML, null, sections);
    }

    private static void flush(List<ParsedSection> sections, String title, Integer page, StringBuilder body) {
        String text = clean(body.toString());
        if (!text.isBlank()) {
            sections.add(new ParsedSection(title, page, text));
        }
        body.setLength(0);
    }

    private static String clean(String raw) {
        return raw.replace("\r", "").replace(' ', ' ').replaceAll("[ \\t]+", " ")
                .replaceAll("\\n{3,}", "\n\n").strip();
    }
}
