package com.ignis.core.ui;

import org.junit.jupiter.api.Test;

import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UILabelWordWrapTest {

    @Test
    void wrapLinesSplitsLongParagraphsWithinAvailableWidth() {
        BufferedImage img = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            Font font = new Font("SansSerif", Font.PLAIN, 16);
            g.setFont(font);
            FontMetrics fm = g.getFontMetrics();
            String text = "Grande Sabio detectou cristais de magiculas e veio de minerio na parede norte da caverna.";
            double maxWidth = 220.0;

            List<String> lines = UILabel.wrapLines(text, fm, maxWidth);

            assertTrue(lines.size() >= 3, "Esperava quebra automatica em multiplas linhas");
            for (String line : lines) {
                assertTrue(fm.stringWidth(line) <= maxWidth, "Linha excedeu largura disponivel: " + line);
            }
        } finally {
            g.dispose();
        }
    }

    @Test
    void wrapLinesPreservesExplicitNewlinesAndHandlesLongWords() {
        BufferedImage img = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setFont(new Font("SansSerif", Font.BOLD, 14));
            FontMetrics fm = g.getFontMetrics();
            List<String> lines = UILabel.wrapLines("Linha um\nPalavraSuperLongaSemEspacos", fm, 90.0);

            assertEquals("Linha um", lines.get(0));
            assertTrue(lines.size() >= 3);
            for (String line : lines) {
                assertTrue(fm.stringWidth(line) <= 90.0, "Token longo excedeu caixa: " + line);
            }
        } finally {
            g.dispose();
        }
    }
}
