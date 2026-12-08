package com.ytdownloader;

import com.formdev.flatlaf.FlatDarculaLaf;
import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.extras.FlatSVGIcon;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/** Tema oscuro tipo IntelliJ (Darcula) e iconos SVG. Debe instalarse antes de crear cualquier componente Swing. */
public final class Theme {
    private Theme() {}

    public static void install() {
        // Estilo IntelliJ: esquinas redondeadas, pestañas con linea inferior
        UIManager.put("Component.arc", 8);
        UIManager.put("Button.arc", 8);
        UIManager.put("TextComponent.arc", 6);
        UIManager.put("ProgressBar.arc", 8);
        UIManager.put("CheckBox.arc", 4);
        UIManager.put("TabbedPane.tabType", "underlined");
        UIManager.put("TabbedPane.showTabSeparators", true);
        UIManager.put("TabbedPane.tabHeight", 34);
        UIManager.put("TabbedPane.tabInsets", new Insets(4, 14, 4, 14));
        UIManager.put("TabbedPane.tabsOverlapBorder", false);
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.width", 12);
        UIManager.put("ToolTip.border", BorderFactory.createEmptyBorder(4, 8, 4, 8));
        ToolTipManager.sharedInstance().setInitialDelay(400);
        try {
            UIManager.setLookAndFeel(new FlatDarculaLaf());
        } catch (Exception e) {
            try { FlatLaf.setup(new FlatDarkLaf()); } catch (Exception ignore) { /* usa el LaF por defecto */ }
        }
    }

    /** Icono SVG de 16x16 desde /icons/NOMBRE.svg (classpath, funciona dentro del jar). */
    public static Icon icon(String name) {
        return new FlatSVGIcon("icons/" + name + ".svg", 16, 16, Theme.class.getClassLoader());
    }

    /** Iconos de la aplicación en varios tamaños para la ventana. */
    public static List<Image> appIcons() {
        List<Image> list = new ArrayList<>();
        for (int s : new int[]{16, 32, 64, 256}) {
            list.add(new FlatSVGIcon("icons/app.svg", s, s, Theme.class.getClassLoader()).getImage());
        }
        return list;
    }
}
