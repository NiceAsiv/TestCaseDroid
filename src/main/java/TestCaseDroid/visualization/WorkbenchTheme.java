package TestCaseDroid.visualization;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;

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
import java.awt.Window;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import javax.swing.SwingUtilities;

/**
 * Centralized FlatLaf theme manager, semantic color palette (Light & Dark),
 * typography helpers, and crisp Java2D vector icons for TestCaseDroid Studio.
 */
public final class WorkbenchTheme {
    private static volatile boolean darkMode = false;
    private static volatile String uiFontFamily;
    private static volatile String monoFontFamily;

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
            UIManager.put("Button.arc", 10);
            UIManager.put("Component.arc", 10);
            UIManager.put("CheckBox.arc", 6);
            UIManager.put("ProgressBar.arc", 10);
            UIManager.put("TextComponent.arc", 10);
            UIManager.put("ScrollBar.thumbArc", 999);
            UIManager.put("ScrollBar.thumbInsets", new java.awt.Insets(2, 2, 2, 2));
            UIManager.put("ScrollBar.width", 10);
            UIManager.put("TabbedPane.showTabSeparators", false);
            UIManager.put("TabbedPane.tabHeight", 36);
            UIManager.put("SplitPane.dividerSize", 6);
            UIManager.put("Tree.rowHeight", 26);
            UIManager.put("Table.rowHeight", 28);
            UIManager.put("Component.focusWidth", 1);

            if (dark) {
                FlatDarkLaf.setup();
            } else {
                FlatLightLaf.setup();
            }
            if (!GraphicsEnvironment.isHeadless()) {
                FlatLaf.updateUI();
                for (Window window : Window.getWindows()) {
                    SwingUtilities.updateComponentTreeUI(window);
                    window.repaint();
                }
            }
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

    private static String uiFontFamily() {
        if (uiFontFamily == null) {
            uiFontFamily = pickFont("Microsoft YaHei UI", "Segoe UI", "PingFang SC", "Inter", Font.SANS_SERIF);
        }
        return uiFontFamily;
    }

    public static Font uiFont(int style, float size) {
        return new Font(uiFontFamily(), style, Math.round(size));
    }

    public static Font monoFont(int style, float size) {
        if (monoFontFamily == null) {
            monoFontFamily = pickFont("JetBrains Mono", "Cascadia Mono", "Consolas", "SF Mono", Font.MONOSPACED);
        }
        return new Font(monoFontFamily, style, Math.round(size));
    }

    private static String pickFont(String... candidates) {
        try {
            if (!GraphicsEnvironment.isHeadless()) {
                Set<String> available = new HashSet<>(Arrays.asList(
                        GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames(Locale.ROOT)));
                for (String c : candidates) {
                    if (available.contains(c)) {
                        return c;
                    }
                }
            }
        } catch (Exception ignored) {
            // Fall through to sans-serif/monospaced logical font.
        }
        return candidates[candidates.length - 1];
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
        button.setBackground(p.accent);
        button.setForeground(Color.WHITE);
        button.setFocusPainted(false);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.putClientProperty("JButton.buttonType", "roundRect");
    }

    public static JButton subtleButton(String text, Icon icon) {
        JButton button = new JButton(text, icon);
        button.setFont(uiFont(Font.PLAIN, 12f));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.setFocusPainted(false);
        button.putClientProperty("JButton.buttonType", "roundRect");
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
                new Color(246, 248, 252), // appBg
                new Color(255, 255, 255), // surface
                new Color(248, 250, 252), // surfaceAlt
                new Color(241, 245, 249), // canvasBg
                new Color(220, 228, 238), // canvasGrid
                new Color(226, 232, 240), // border
                new Color(15, 23, 42),    // textPrimary
                new Color(71, 85, 105),   // textSecondary
                new Color(100, 116, 139), // textMuted
                new Color(37, 99, 235),   // accent (Indigo/Blue)
                new Color(219, 234, 254), // accentSoft
                new Color(16, 185, 129),  // emerald
                new Color(236, 253, 245), // emeraldSoft
                new Color(245, 158, 11),  // amber
                new Color(254, 243, 199), // amberSoft
                new Color(225, 29, 72),   // rose
                new Color(255, 228, 230), // roseSoft
                new Color(124, 58, 237),  // violet
                new Color(243, 232, 255), // violetSoft
                new Color(148, 163, 184), // edgeDefault
                new Color(15, 23, 42, 22) // shadow
        );

        public static final Palette DARK = new Palette(
                new Color(15, 23, 42),    // appBg (#0F172A)
                new Color(30, 41, 59),    // surface (#1E293B)
                new Color(23, 32, 48),    // surfaceAlt
                new Color(13, 20, 36),    // canvasBg
                new Color(33, 45, 66),    // canvasGrid
                new Color(51, 65, 85),    // border (#334155)
                new Color(241, 245, 249), // textPrimary
                new Color(148, 163, 184), // textSecondary
                new Color(100, 116, 139), // textMuted
                new Color(59, 130, 246),  // accent (#3B82F6)
                new Color(30, 58, 138),   // accentSoft
                new Color(52, 211, 153),  // emerald
                new Color(20, 58, 50),    // emeraldSoft
                new Color(251, 191, 36),  // amber
                new Color(69, 49, 18),    // amberSoft
                new Color(251, 113, 133), // rose
                new Color(69, 24, 38),    // roseSoft
                new Color(167, 139, 250), // violet
                new Color(49, 34, 82),    // violetSoft
                new Color(100, 116, 139), // edgeDefault
                new Color(0, 0, 0, 85)    // shadow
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
