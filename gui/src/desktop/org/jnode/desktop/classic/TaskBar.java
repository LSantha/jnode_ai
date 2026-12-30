/*
 * $Id$
 *
 * Copyright (C) 2003-2015 JNode.org
 *
 * This library is free software; you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published
 * by the Free Software Foundation; either version 2.1 of the License, or
 * (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but 
 * WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public 
 * License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this library; If not, write to the Free Software Foundation, Inc., 
 * 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301 USA.
 */
 
package org.jnode.desktop.classic;

import gnu.java.security.action.SetPropertyAction;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.GraphicsConfiguration;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.AccessController;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.Timer;
import java.util.TimerTask;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;
import javax.swing.border.BevelBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.metal.DefaultMetalTheme;
import javax.swing.plaf.metal.MetalLookAndFeel;
import javax.swing.plaf.metal.OceanTheme;

import org.apache.log4j.Logger;
import org.jnode.awt.JNodeGraphicsConfiguration;
import org.jnode.awt.JNodeToolkit;
import org.jnode.awt.swingpeers.JNodeOceanTheme;
import org.jnode.plugin.ExtensionPoint;

/**
 * @author Levente S\u00e1ntha
 */
public class TaskBar extends JPanel {
    private static final long serialVersionUID = 1L;
    static final Logger log = Logger.getLogger(TaskBar.class);
    private static final Class<?>[] mainTypes = {String[].class};
    JButton startButton;
    JPopupMenu startMenu;
    WindowBar windowBar;
    JMenuItem quitMI;
    JMenuItem haltMI;
    JMenuItem restartMI;
    JMenuItem desktopColorMI;
    Desktop desktop;
    Clock clock;
    JMenuItem[] chgSizeMenuItem;

    public TaskBar(Desktop desk, ExtensionPoint appsEP) {
        this.desktop = desk;
        BorderLayout layout = new BorderLayout();
        layout.setHgap(5);
        layout.setVgap(0);
        setLayout(layout);
        setBorder(new BevelBorder(BevelBorder.RAISED));
        startButton = new JButton("JNode", new ImageIcon(Desktop.loadImage("jnode_icon.png"))) {
            @Override
            protected void paintComponent(java.awt.Graphics g) {
                super.paintComponent(g);
                // Crisp 1px outline (see WindowBar.FrameWrapper).
                g.setColor(new java.awt.Color(0x545454));
                g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
            }
        };
        startButton.setToolTipText("JNode Menu");

        add(startButton, BorderLayout.WEST);
        startMenu = new JPopupMenu();

        // Nimbus derived colours can paint dark on the very first paint
        // of a menu; repaint on selection change so any first-paint
        // colour error is corrected on the next EDT tick.
        javax.swing.MenuSelectionManager.defaultManager().addChangeListener(
            new javax.swing.event.ChangeListener() {
                public void stateChanged(javax.swing.event.ChangeEvent e) {
                    SwingUtilities.invokeLater(new Runnable() {
                        public void run() {
                            startMenu.repaint();
                            if (desktop.desktopMenu != null) {
                                desktop.desktopMenu.repaint();
                            }
                            javax.swing.MenuElement[] path =
                                javax.swing.MenuSelectionManager.defaultManager().getSelectedPath();
                            if ((path != null) && (path.length > 0)) {
                                java.awt.Component c = path[path.length - 1].getComponent();
                                if (c instanceof JPopupMenu) {
                                    c.repaint();
                                }
                            }
                        }
                    });
                }
            });

        JMenu guiTestsMenu = new JMenu("GUI Tests");
        startMenu.add(guiTestsMenu);
        guiTestsMenu.add(createMenuItem("AWT Compendium", "org.jnode.test.gui.AwtCompendium"));

        JMenu awtMenu = new JMenu("AWT tests");
        startMenu.add(awtMenu);
        awtMenu.add(createMenuItem("AWTDemo", "org.jnode.test.gui.AWTDemo"));
        awtMenu.add(createMenuItem("AWTFrameTest", "org.jnode.test.gui.AWTFrameTest"));
        awtMenu.add(createMenuItem("AWTMenuBuilderTest", "org.jnode.test.gui.AWTMenuBuilderTest"));
        awtMenu.add(createMenuItem("AWTMenuTest", "org.jnode.test.gui.AWTMenuTest"));
        awtMenu.add(createMenuItem("AWTTest", "org.jnode.test.gui.AWTTest"));
        awtMenu.add(createMenuItem("RobotTest", "org.jnode.test.gui.RobotTest"));

        JMenu swingMenu = new JMenu("Swing tests");
        startMenu.add(swingMenu);
        swingMenu.add(createMenuItem("Editor", "org.jnode.test.gui.Editor"));
        swingMenu.add(createMenuItem("SwingTest", "org.jnode.test.gui.SwingTest"));
        swingMenu.add(createMenuItem("JTableTest", "org.jnode.test.gui.JTableTest"));
        swingMenu.add(createMenuItem("JTreeTest", "org.jnode.test.gui.JTreeTest"));
        swingMenu.add(createMenuItem("JInternalFrameTest", "org.jnode.test.gui.JInternalFrameTest"));
        swingMenu.add(createMenuItem("JDPTest", "org.jnode.test.gui.JDPTest"));

        JMenu gamesMenu = new JMenu("Games");
        startMenu.add(gamesMenu);

        gamesMenu.add(createMenuItem("Tetris", "org.jnode.games.tetris.Tetris"));
        gamesMenu.add(createMenuItem("BoxWorld", "org.jnode.games.boxworld.BoxWorld"));
        gamesMenu.add(createMenuItem("Rubik", "org.jnode.games.rubik.Rubik"));

        JMenu toolsMenu = new JMenu("Tools");
        startMenu.add(toolsMenu);

        toolsMenu.add(createMenuItem("Console", "org.jnode.apps.console.SwingConsole"));

        JMenu settingsMenu = new JMenu("Settings");
        startMenu.add(settingsMenu);
        JMenu resMenu = new JMenu("Screen Resolution");
        settingsMenu.add(resMenu);
        
        int i = 0;
        GraphicsConfiguration[] configs = ((JNodeToolkit) Toolkit.getDefaultToolkit()).getConfigurations();
        chgSizeMenuItem = new JMenuItem[configs.length];
        for (GraphicsConfiguration config : configs) {
            Action a = new ChangeScreenResolution((JNodeGraphicsConfiguration) config);
            resMenu.add(new JMenuItem(a));
            chgSizeMenuItem[i++] = new JMenuItem(a);
        }

        JMenu lfMenu = new JMenu("Look & Feel");
        settingsMenu.add(lfMenu);
        UIManager.LookAndFeelInfo[] lafs = UIManager.getInstalledLookAndFeels();
        for (i = 0; i < lafs.length; ++i) {
            final UIManager.LookAndFeelInfo laf = lafs[i];
            String name = laf.getName();
            // "Metal" is replaced by the explicit Metal theme items
            // below; "Nimbus" likewise: newer classlibs register it
            // as an installed L&F, which would duplicate the
            // explicit Nimbus item added after this loop.
            if (!"Metal".equals(name) && !"Nimbus".equals(name)) {
                JMenuItem item = new JMenuItem(name);
                item.addActionListener(new SetLFAction(laf));
                lfMenu.add(item);
            }
        }

        JMenuItem nimbus = new JMenuItem("Nimbus");
        lfMenu.add(nimbus);
        nimbus.addActionListener(new SetLFAction("javax.swing.plaf.nimbus.NimbusLookAndFeel"));

        JMenuItem metal_theme = new JMenuItem("Metal Default");
        lfMenu.add(metal_theme);
        metal_theme.addActionListener(new SetLFAction("javax.swing.plaf.metal.MetalLookAndFeel") {
            public void actionPerformed(ActionEvent e) {
                MetalLookAndFeel.setCurrentTheme(new DefaultMetalTheme());
                super.actionPerformed(e);
            }
        });

        JMenuItem ocean_theme = new JMenuItem("Metal Ocean");
        lfMenu.add(ocean_theme);
        ocean_theme.addActionListener(new SetLFAction("javax.swing.plaf.metal.MetalLookAndFeel") {
            public void actionPerformed(ActionEvent e) {
                MetalLookAndFeel.setCurrentTheme(new OceanTheme());
                super.actionPerformed(e);
            }
        });

        JMenuItem jnode_theme = new JMenuItem("JNode");
        lfMenu.add(jnode_theme);
        jnode_theme.addActionListener(new SetLFAction("javax.swing.plaf.metal.MetalLookAndFeel") {
            public void actionPerformed(ActionEvent e) {
                MetalLookAndFeel.setCurrentTheme(new JNodeOceanTheme());
                super.actionPerformed(e);
            }
        });

        JMenuItem vga_theme = new JMenuItem("VGA");
        lfMenu.add(vga_theme);
        vga_theme.addActionListener(new SetLFAction("org.jnode.laf.vga.VGALookAndFeel"));
        settingsMenu.add(desktopColorMI = new JMenuItem("Desktop color"));
        final JCheckBoxMenuItem desktopImage = new JCheckBoxMenuItem("Desktop image");
        desktopImage.setSelected(false);
        desktopImage.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                desktop.enableBackgroundImage(desktopImage.isSelected());
            }
        });
        settingsMenu.add(desktopImage);
        JMenu exitMenu = new JMenu("Exit");
        startMenu.add(exitMenu);
        exitMenu.add(quitMI = new JMenuItem("Quit"));
        exitMenu.add(restartMI = new JMenuItem("Restart"));
        exitMenu.add(haltMI = new JMenuItem("Halt"));
        windowBar = new WindowBar();
        add(windowBar, BorderLayout.CENTER);
        clock = new Clock();
        add(clock, BorderLayout.EAST);
    }
    
    private static void invalidateTree(java.awt.Container c) {
        c.invalidate();
        for (int i = 0; i < c.getComponentCount(); i++) {
            java.awt.Component child = c.getComponent(i);
            child.invalidate();
            if (child instanceof java.awt.Container) {
                invalidateTree((java.awt.Container) child);
            }
        }
    }

    private class SetLFAction implements ActionListener {
        private LookAndFeel lf;
        private final String lfName;

        public SetLFAction(UIManager.LookAndFeelInfo lfInfo) {
            this.lfName = lfInfo.getClassName();
        }

        public SetLFAction(String lfName) {
            this.lfName = lfName;
        }

        public void actionPerformed(ActionEvent e) {
            if (lf == null) {
                try {
                    Class<?> c = Thread.currentThread().getContextClassLoader().loadClass(lfName);
                    this.lf = (LookAndFeel) c.newInstance();
                } catch (Exception ex) {
                    log.error("Error crating look & feel " + lfName, ex);
                    return;
                }
            }

            try {
                UIManager.setLookAndFeel(lf);
                // Drop the Nimbus DesktopPane background painter: it
                // repaints the whole desktop with gradients on every
                // repaint (slow, and its translucent colours render
                // opaque on JNode). NimbusStyle reads the painter from
                // the look & feel's own defaults table, so remove it
                // there. No-op for other look & feels.
                if (lf instanceof javax.swing.plaf.nimbus.NimbusLookAndFeel) {
                    ((javax.swing.plaf.nimbus.NimbusLookAndFeel) lf).getDefaults()
                        .put("DesktopPane[Enabled].backgroundPainter", null);
                }
                UIManager.getDefaults().put("DesktopPane[Enabled].backgroundPainter", null);
                // Force evaluation of Nimbus palette derived colours so
                // first paints do not flash dark (see SwingToolkit).
                final String[] paletteKeys = {"text", "control", "nimbusBase", "nimbusBlueGrey",
                    "nimbusOrange", "nimbusGreen", "nimbusRed", "nimbusBorder", "nimbusSelection",
                    "nimbusInfoBlue", "nimbusAlertYellow", "nimbusFocus", "nimbusSelectedText",
                    "nimbusSelectionBackground", "nimbusDisabledText", "nimbusLightBackground",
                    "infoText", "info", "menuText", "menu", "scrollbar", "controlText",
                    "controlHighlight", "controlLHighlight", "controlShadow", "controlDkShadow",
                    "textHighlight", "textHighlightText", "textInactiveText", "desktop",
                    "activeCaption", "inactiveCaption", "textForeground", "textBackground", "background"};
                for (String paletteKey : paletteKeys) {
                    try {
                        UIManager.getColor(paletteKey);
                    } catch (Throwable ignore) {
                    }
                }
                try {
                    java.awt.image.BufferedImage warmImg = new java.awt.image.BufferedImage(
                            200, 200, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                    java.awt.Graphics2D warmG = warmImg.createGraphics();
                    javax.swing.JPopupMenu warmMenu = new javax.swing.JPopupMenu();
                    warmMenu.add(new javax.swing.JMenuItem("warm"));
                    warmMenu.setSize(120, 60);
                    warmMenu.paint(warmG);
                    javax.swing.JButton warmButton = new javax.swing.JButton("warm");
                    warmButton.setSize(120, 30);
                    warmG.translate(0, 70);
                    warmButton.paint(warmG);
                    warmG.translate(0, -70);
                    warmG.dispose();
                } catch (Throwable ignore) {
                }
            } catch (UnsupportedLookAndFeelException ex) {
                log.error("", ex);
                return;
            }
            //TODO review this, Classpath plaf code is still instable failures can occure
            //so we try to minimise the effect of a failure
            try {
                SwingUtilities.updateComponentTreeUI(desktop.desktopFrame.getTopLevelRootComponent());
            } catch (Exception x) {
                log.error("", x);
            }
            try {
                SwingUtilities.updateComponentTreeUI(startMenu);
            } catch (Exception x) {
                log.error("", x);
            }
            try {
                SwingUtilities.updateComponentTreeUI(desktop.desktopMenu);
            } catch (Exception x) {
                log.error("", x);
            }
            try {
                // Peer preferred sizes depend on the L&F (fonts and
                // metrics): re-run the AWT layout so components get
                // bounds for the new look & feel instead of keeping
                // bounds computed under the old one (clipped text).
                // The AWT root validate alone does not descend into
                // Windows (validateTree stops at Window boundaries),
                // so internal frames kept their old-L&F bounds
                // (truncated button labels after a switch): validate
                // every showing AWT window, then the Swing tree so
                // peer bounds sync from the new AWT bounds.
                invalidateTree(desktop.desktopFrame.getAwtRoot());
                desktop.desktopFrame.getAwtRoot().validate();
                for (java.awt.Window w : java.awt.Window.getWindows()) {
                    if (w.isShowing()) {
                        // validate() alone is a no-op on a tree
                        // still marked valid (updateComponentTreeUI
                        // only invalidates the Swing side), and
                        // Component.preferredSize() caches per
                        // component while valid - so invalidate
                        // every component in the tree first.
                        invalidateTree(w);
                        w.validate();
                    }
                }
                desktop.desktopFrame.getTopLevelRootComponent().validate();
            } catch (Exception x) {
                log.error("", x);
            }
            // No save/restore of the desktop background colour here:
            // DesktopFrame installs it as a ColorUIResource by
            // default, so installDefaults follows the new L&F's
            // Desktop.background (brown under Metal, light under
            // Nimbus). A user-saved colour is a plain Color and is
            // preserved by installDefaults across switches.
        }
    }

    class ChangeScreenResolution extends AbstractAction implements Runnable {
        private static final long serialVersionUID = 1L;
        private final JNodeGraphicsConfiguration config;

        public ChangeScreenResolution(JNodeGraphicsConfiguration config) {
            super("Set to " + config.toString());
            this.config = config;
        }

        @Override
        public void run() {
            ((JNodeToolkit) Toolkit.getDefaultToolkit()).changeScreenSize(config);
            desktop.desktopFrame.getAwtRoot().repaint();
            AccessController.doPrivileged(new SetPropertyAction("jnode.awt.screensize", config.toString()));
        }

        @Override
        public void actionPerformed(ActionEvent event) {
            SwingUtilities.invokeLater(this);
        }
    }

    private JMenuItem createMenuItem(final String label, final String classname) {
        final JMenuItem mi = new JMenuItem(label);
        mi.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent event) {
                startApp(label, classname, mi);
            }
        });
        return mi;
    }

    final void startApp(final String name, final String className, final JMenuItem mi) {
        try {
            final Runnable runner = new Runnable() {
                public void run() {
                    try {
                        mi.setEnabled(false);
                        final ClassLoader cl = Thread.currentThread().getContextClassLoader();
                        final Class<?> cls = cl.loadClass(className);
                        final Method main = cls.getMethod("main", mainTypes);
                        final Object[] args = {new String[0]};
                        main.invoke(null, args);
                    } catch (Throwable ex) {
                        // Catch Throwable (not just Exception): an
                        // Error from class loading/static init used
                        // to kill this thread with the menu item left
                        // disabled forever -- after any failed launch
                        // (e.g. the first one after an L&F switch)
                        // every later click on that launcher did
                        // nothing.
                        Throwable cause = (ex instanceof InvocationTargetException)
                                ? ex.getCause() : ex;
                        log.error("Error in starting class " + className,
                                cause != null ? cause : ex);
                    } finally {
                        mi.setEnabled(true);
                    }
                }
            };
            final Thread t = new Thread(runner);
            t.start();
        } catch (SecurityException ex) {
            log.error("Security exception in starting class " + className, ex);
        }
    }

    static class Clock extends JLabel {
        private static final long serialVersionUID = 1L;
        private Timer timer;
        private TimerTask task;

        Clock() {
            // Centered with symmetric insets (the old
            // (1,1,1,5) border left-aligned the digits).
            setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
            setBorder(new EmptyBorder(1, 6, 1, 6));
            timer = new Timer(true);
            startTimer();
        }

        public void setVisible(boolean v) {
            if (v) {
                if (task == null) {
                    startTimer();
                }
            } else {
                if (task != null) {
                    task.cancel();
                    task = null;
                }
            }
            super.setVisible(v);
        }

        private void startTimer() {
            timer.schedule(task = new TimerTask() {
                Calendar calendar = new GregorianCalendar();

                public void run() {
                    calendar.setTimeInMillis(System.currentTimeMillis());
                    final int h = calendar.get(Calendar.HOUR_OF_DAY);
                    final int m = calendar.get(Calendar.MINUTE);
                    SwingUtilities.invokeLater(new Runnable() {
                        public void run() {
                            // insure that the modification of swing component
                            // is done in the awt event dispatcher thread
                            setText((h < 10 ? "0" : "") + h + ":" + (m < 10 ? "0" : "") + m);
                        }
                    });
                }
            }, 0, 60 * 1000);
        }

        void stop() {
            timer.cancel();
        }
    }
}
