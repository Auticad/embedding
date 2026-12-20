package it.embedding.document.parse;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifica l'estrazione da DOCX con Apache POI: utile a ogni aggiornamento della libreria. */
class DocumentParserDocxTest {

    private final DocumentParser parser = new DocumentParser();

    @TempDir
    Path tmp;

    private Path creaDocx() throws IOException {
        Path file = tmp.resolve("prova.docx");
        try (XWPFDocument doc = new XWPFDocument(); OutputStream out = Files.newOutputStream(file)) {
            XWPFParagraph titolo = doc.createParagraph();
            titolo.setStyle("Heading1");
            titolo.createRun().setText("Le fasi della Luna");

            XWPFParagraph corpo = doc.createParagraph();
            corpo.createRun().setText("La Luna riflette la luce del Sole.");

            XWPFParagraph titolo2 = doc.createParagraph();
            titolo2.setStyle("Heading1");
            titolo2.createRun().setText("Le stagioni");

            XWPFParagraph corpo2 = doc.createParagraph();
            corpo2.createRun().setText("L'asse terrestre e' inclinato di circa 23,4 gradi.");

            XWPFTable tabella = doc.createTable(1, 2);
            tabella.getRow(0).getCell(0).setText("Solstizio");
            tabella.getRow(0).getCell(1).setText("21 giugno");
            doc.write(out);
        }
        return file;
    }

    @Test
    void riconosceIlDocxDalContenutoEDallEstensione() throws IOException {
        Path file = creaDocx();
        assertThat(parser.sniff(file, "prova.docx")).isEqualTo(DocType.DOCX);
    }

    @Test
    void estraeSezioniTestoETabelle() throws IOException {
        ParsedDocument parsed = parser.parse(creaDocx(), DocType.DOCX);

        assertThat(parsed.type()).isEqualTo(DocType.DOCX);
        assertThat(parsed.sections()).hasSize(2);
        assertThat(parsed.sections().get(0).title()).isEqualTo("Le fasi della Luna");
        assertThat(parsed.sections().get(0).text()).contains("riflette la luce del Sole");
        assertThat(parsed.sections().get(1).title()).isEqualTo("Le stagioni");
        assertThat(parsed.sections().get(1).text())
                .contains("23,4 gradi")
                .contains("Solstizio | 21 giugno");
    }
}
