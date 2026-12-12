package TestCaseDroid.visualization;

import com.formdev.flatlaf.FlatDarculaLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatIntelliJLaf;

import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.UIManager;
import javax.swing.border.Border;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.io.InputStream;
import java.io.IOException;
import java.awt.FontFormatException;
import javax.swing.plaf.FontUIResource;
import javax.swing.plaf.ColorUIResource;

/**
 * Centralized FlatLaf theme manager, semantic color palette (Light & Dark),
 * typography helpers, and crisp Java2D vector icons for TestCaseDroid Studio.
 */
public final class WorkbenchTheme {
    private static volatile boolean darkMode = false;
    private static final Font UI_FONT = loadFont();

    private static Font loadFont() {
        try (InputStream font = WorkbenchTheme.class.getResourceAsStream("/fonts/OPPO Sans 4.0.ttf")) {
            if (font != null) return Font.createFont(Font.TRUETYPE_FONT, font);
        } catch (IOException | FontFormatException ignored) {
            // Keep the workbench usable on JREs without support for this font.
        }
        return new Font(Font.SANS_SERIF, Font.PLAIN, 13);
    }

    private WorkbenchTheme() {
    }

    public static boolean isDark() {
        return darkMode;
    }

    public static Palette palette() {
        return darkMode ? Palette.DARK : Palette.LIGHT;
    }

    public static void install(boolean dark) {
        darkMode = dark;
        try {
            if (dark) FlatDarculaLaf.setup();
            else FlatIntelliJLaf.setup();
            Palette p = palette();
            UIManager.put("defaultFont", new FontUIResource(uiFont(Font.PLAIN, 13)));
            for (String key : new String[]{"Panel", "SplitPane", "TabbedPane", "ToolBar", "CheckBox"}) {
                UIManager.put(key + ".background", new ColorUIResource(p.appBg));
            }
            for (String key : new String[]{"TextArea", "TextField", "ComboBox", "List", "Tree", "Table",
                    "Viewport", "FormattedTextField", "Button", "ToggleButton", "TableHeader", "ScrollPane"}) {
                UIManager.put(key + ".background", new ColorUIResource(p.surface));
                UIManager.put(key + ".foreground", new ColorUIResource(p.textPrimary));
            }
            for (String key : new String[]{"Table", "Tree", "List", "ToggleButton"}) {
                UIManager.put(key + ".selectionBackground", new ColorUIResource(p.accentSoft));
                UIManager.put(key + ".selectionForeground", new ColorUIResource(p.textPrimary));
            }
            UIManager.put("TextArea.inactiveBackground", new ColorUIResource(p.surface));
            UIManager.put("Table.selectionInactiveBackground", new ColorUIResource(p.accentSoft));
            UIManager.put("Table.selectionInactiveForeground", new ColorUIResource(p.textPrimary));
            UIManager.put("TextArea.inactiveForeground", new ColorUIResource(p.textPrimary));
            UIManager.put("ToggleButton.selectedBackground", new ColorUIResource(p.accentSoft));
            UIManager.put("Component.borderColor", new ColorUIResource(p.border));
            UIManager.put("Button.borderColor", new ColorUIResource(p.border));
            UIManager.put("TabbedPane.underlineColor", new ColorUIResource(p.accent));
            UIManager.put("TabbedPane.selectedBackground", new ColorUIResource(p.surface));
            UIManager.put("TabbedPane.tabInsets", new java.awt.Insets(0, 12, 0, 12));
            UIManager.put("Button.margin", new java.awt.Insets(4, 10, 4, 10));
            UIManager.put("Button.arc", 6);
            UIManager.put("Component.arc", 6);
            UIManager.put("TextComponent.arc", 6);
            UIManager.put("ScrollBar.thumbArc", 8);
            UIManager.put("ScrollBar.width", 10);
            UIManager.put("TabbedPane.tabHeight", 36);
            UIManager.put("SplitPane.dividerSize", 5);
            UIManager.put("Tree.rowHeight", 25);
            UIManager.put("Table.rowHeight", 30);
            UIManager.put("Component.focusWidth", 1);
            if (!GraphicsEnvironment.isHeadless()) FlatLaf.updateUI();
        } catch (Exception ignored) {
            if (!GraphicsEnvironment.isHeadless()) {
                try {
                    UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
                } catch (Exception ignoredFallback) {
                    // Keep default Swing LAF in restricted environments.
                }
            }
        }
    }

    public static void toggleTheme() {
        install(!darkMode);
    }

    public static Font uiFont(int style, float size) {
        return UI_FONT.deriveFont(style, size);
    }

    public static Font codeFont(int style, float size) {
        return uiFont(style, size);
    }

    public static Border cardBorder() {
        Palette p = palette();
        return BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(p.border, 1, true),
                BorderFactory.createEmptyBorder(10, 12, 10, 12));
    }

    public static JButton primaryButton(String text, Icon icon) {
        JButton button = new JButton(text, icon);
        stylePrimaryButton(button);
        return button;
    }

    public static void stylePrimaryButton(JButton button) {
        Palette p = palette();
        button.setFont(uiFont(Font.BOLD, 12.5f));
        button.setBackground(darkMode ? new Color(0x3574F0) : p.accent);
        button.setForeground(Color.WHITE);
        button.setFocusPainted(false);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.setMargin(new java.awt.Insets(4, 10, 4, 10));
    }

    public static JButton subtleButton(String text, Icon icon) {
        JButton button = new JButton(text, icon);
        button.setFont(uiFont(Font.PLAIN, 12f));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.setFocusPainted(false);
        button.setMargin(new java.awt.Insets(4, 10, 4, 10));
        return button;
    }

    public static void applyPlaceholder(JComponent field, String placeholder) {
        field.putClientProperty("JTextField.placeholderText", placeholder);
    }

    /**
     * Semantic color tokens for Light and Dark modes.
     */
    public static final class Palette {
        public static final Palette LIGHT = new Palette(
                new Color(247, 248, 250), // appBg
                new Color(255, 255, 255), // surface
                new Color(248, 250, 252), // surfaceAlt
                new Color(251, 252, 254), // canvasBg
                new Color(220, 228, 238), // canvasGrid
                new Color(226, 232, 240), // border
                new Color(15, 23, 42),    // textPrimary
                new Color(71, 85, 105),   // textSecondary
                new Color(100, 116, 139), // textMuted
                new Color(49, 95, 184),   // accent (Indigo/Blue)
                new Color(219, 234, 254), // accentSoft
                new Color(16, 125, 98),  // emerald
                new Color(236, 253, 245), // emeraldSoft
                new Color(183, 102, 14),  // amber
                new Color(254, 243, 199), // amberSoft
                new Color(225, 29, 72),   // rose
                new Color(255, 228, 230), // roseSoft
                new Color(124, 58, 237),  // violet
                new Color(243, 232, 255), // violetSoft
                new Color(148, 163, 184), // edgeDefault
                new Color(15, 23, 42, 22) // shadow
        );

        public static final Palette DARK = new Palette(
                new Color(0x2B2D30), new Color(0x1E1F22), new Color(0x303237),
                new Color(0x1E1F22), new Color(0x303237), new Color(0x43454A),
                new Color(0xDFE1E5), new Color(0xBCBEC4), new Color(0xA8ADBD),
                new Color(0x548AF7), new Color(0x253C60), new Color(0x73C991),
                new Color(0x203E32), new Color(0xE8A85B), new Color(0x49361E),
                new Color(0xF68383), new Color(0x502729), new Color(0xBD9AFF),
                new Color(0x3B3154), new Color(0x748299), new Color(0, 0, 0, 55)
        );

        public final Color appBg;
        public final Color surface;
        public final Color surfaceAlt;
        public final Color canvasBg;
        public final Color canvasGrid;
        public final Color border;
        public final Color textPrimary;
        public final Color textSecondary;
        public final Color textMuted;
        public final Color accent;
        public final Color accentSoft;
        public final Color emerald;
        public final Color emeraldSoft;
        public final Color amber;
        public final Color amberSoft;
        public final Color rose;
        public final Color roseSoft;
        public final Color violet;
        public final Color violetSoft;
        public final Color edgeDefault;
        public final Color shadow;

        private Palette(Color appBg, Color surface, Color surfaceAlt,
                        Color canvasBg, Color canvasGrid, Color border,
                        Color textPrimary, Color textSecondary, Color textMuted,
                        Color accent, Color accentSoft,
                        Color emerald, Color emeraldSoft,
                        Color amber, Color amberSoft,
                        Color rose, Color roseSoft,
                        Color violet, Color violetSoft,
                        Color edgeDefault, Color shadow) {
            this.appBg = appBg;
            this.surface = surface;
            this.surfaceAlt = surfaceAlt;
            this.canvasBg = canvasBg;
            this.canvasGrid = canvasGrid;
            this.border = border;
            this.textPrimary = textPrimary;
            this.textSecondary = textSecondary;
            this.textMuted = textMuted;
            this.accent = accent;
            this.accentSoft = accentSoft;
            this.emerald = emerald;
            this.emeraldSoft = emeraldSoft;
            this.amber = amber;
            this.amberSoft = amberSoft;
            this.rose = rose;
            this.roseSoft = roseSoft;
            this.violet = violet;
            this.violetSoft = violetSoft;
            this.edgeDefault = edgeDefault;
            this.shadow = shadow;
        }
    }

    /**
     * Crisp, resolution-independent vector badges & toolbar icons.
     */
    public enum VectorIconKind {
        BRAND, PLAY, FOLDER, THEME, SEARCH, FIT, LAYOUT, EXPORT, PATH, CODE
    }

    public static Icon badgeIcon(final String letter, final Color bg, final Color fg) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setColor(bg);
                g2.fill(new RoundRectangle2D.Double(x, y + 1, 16, 16, 6, 6));
                g2.setColor(fg);
                g2.setFont(uiFont(Font.BOLD, 10f));
                FontMetrics fm = g2.getFontMetrics();
                int tx = x + (16 - fm.stringWidth(letter)) / 2;
                int ty = y + 1 + ((16 - fm.getHeight()) / 2) + fm.getAscent();
                g2.drawString(letter, tx, ty);
                g2.dispose();
            }

            @Override
            public int getIconWidth() {
                return 16;
            }

            @Override
            public int getIconHeight() {
                return 18;
            }
        };
    }

    public static Icon icon(final VectorIconKind kind, final int size, final Color explicitColor) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Palette p = palette();
                Color stroke = explicitColor != null ? explicitColor : p.textPrimary;
                g2.translate(x, y);
                g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

                switch (kind) {
                    case BRAND: {
                        g2.setColor(p.accent);
                        g2.fill(new RoundRectangle2D.Double(0, 0, size, size, 8, 8));
                        g2.setColor(Color.WHITE);
                        int r = 3;
                        g2.fill(new Ellipse2D.Double(4, size / 2.0 - r, r * 2, r * 2));
                        g2.fill(new Ellipse2D.Double(size - 9, 4, r * 2, r * 2));
                        g2.fill(new Ellipse2D.Double(size - 9, size - 10, r * 2, r * 2));
                        g2.drawLine(7, size / 2, size - 7, 7);
                        g2.drawLine(7, size / 2, size - 7, size - 7);
                        break;
                    }
                    case PLAY: {
                        g2.setColor(stroke);
                        Path2D tri = new Path2D.Double();
                        tri.moveTo(4, 3);
                        tri.lineTo(size - 3, size / 2.0);
                        tri.lineTo(4, size - 3);
                        tri.closePath();
                        g2.fill(tri);
                        break;
                    }
                    case FOLDER: {
                        g2.setColor(stroke);
                        g2.draw(new RoundRectangle2D.Double(2, 4, size - 4, size - 6, 3, 3));
                        g2.drawLine(2, 6, size / 2 - 1, 6);
                        break;
                    }
                    case THEME: {
                        g2.setColor(stroke);
                        if (darkMode) {
                            g2.draw(new Ellipse2D.Double(4, 4, size - 8, size - 8));
                            g2.drawLine(size / 2, 1, size / 2, 2);
                            g2.drawLine(size / 2, size - 2, size / 2, size - 1);
                            g2.drawLine(1, size / 2, 2, size / 2);
                            g2.drawLine(size - 2, size / 2, size - 1, size / 2);
                        } else {
                            g2.drawArc(3, 3, size - 6, size - 6, 45, 260);
                        }
                        break;
                    }
                    case SEARCH: {
                        g2.setColor(stroke);
                        int d = size - 7;
                        g2.draw(new Ellipse2D.Double(2, 2, d, d));
                        g2.drawLine(2 + d - 1, 2 + d - 1, size - 2, size - 2);
                        break;
                    }
                    case FIT: {
                        g2.setColor(stroke);
                        g2.drawLine(2, 6, 2, 2);
                        g2.drawLine(2, 2, 6, 2);
                        g2.drawLine(size - 6, 2, size - 2, 2);
                        g2.drawLine(size - 2, 2, size - 2, 6);
                        g2.drawLine(2, size - 6, 2, size - 2);
                        g2.drawLine(2, size - 2, 6, size - 2);
                        g2.drawLine(size - 6, size - 2, size - 2, size - 2);
                        g2.drawLine(size - 2, size - 6, size - 2, size - 2);
                        break;
                    }
                    case LAYOUT: {
                        g2.setColor(stroke);
                        g2.draw(new RoundRectangle2D.Double(2, 2, 5, 5, 2, 2));
                        g2.draw(new RoundRectangle2D.Double(size - 7, 2, 5, 5, 2, 2));
                        g2.draw(new RoundRectangle2D.Double(size / 2.0 - 2.5, size - 7, 5, 5, 2, 2));
                        g2.drawLine(4, 7, size / 2, size - 7);
                        g2.drawLine(size - 4, 7, size / 2, size - 7);
                        break;
                    }
                    case EXPORT: {
                        g2.setColor(stroke);
                        g2.drawLine(size / 2, 2, size / 2, size - 6);
                        g2.drawLine(size / 2 - 3, size - 9, size / 2, size - 6);
                        g2.drawLine(size / 2 + 3, size - 9, size / 2, size - 6);
                        g2.drawLine(3, size - 3, size - 3, size - 3);
                        break;
                    }
                    case PATH: {
                        g2.setColor(stroke);
                        g2.fill(new Ellipse2D.Double(2, size - 6, 4, 4));
                        g2.fill(new Ellipse2D.Double(size - 6, 2, 4, 4));
                        Path2D curve = new Path2D.Double();
                        curve.moveTo(4, size - 4);
                        curve.curveTo(size / 2.0, size - 4, size / 2.0, 4, size - 4, 4);
                        g2.draw(curve);
                        break;
                    }
                    case CODE:
                    default: {
                        g2.setColor(stroke);
                        g2.drawLine(5, 4, 2, size / 2);
                        g2.drawLine(2, size / 2, 5, size - 4);
                        g2.drawLine(size - 5, 4, size - 2, size / 2);
                        g2.drawLine(size - 2, size / 2, size - 5, size - 4);
                        break;
                    }
                }
                g2.dispose();
            }

            @Override
            public int getIconWidth() {
                return size;
            }

            @Override
            public int getIconHeight() {
                return size;
            }
        };
    }
}
