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

import java.awt.AWTError;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.ContainerEvent;
import java.awt.event.ContainerListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.net.URL;

import javax.imageio.ImageIO;
import javax.swing.DefaultDesktopManager;
import javax.swing.JButton;
import javax.swing.JColorChooser;
import javax.swing.JComponent;
import javax.swing.JDesktopPane;
import javax.swing.JFrame;
import javax.swing.JInternalFrame;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

import org.apache.log4j.Logger;
import org.jnode.awt.JNodeAwtContext;
import org.jnode.awt.JNodeToolkit;
import org.jnode.awt.swingpeers.JNodeOceanTheme;
import org.jnode.plugin.ExtensionPoint;
import org.jnode.plugin.PluginClassLoader;
import org.jnode.vm.VmSystem;

/**
 * @author Levente S\u00e1ntha
 */
public class Desktop implements Runnable {

    static final Logger log = Logger.getLogger(Desktop.class);

    TaskBar taskBar;
    JPopupMenu desktopMenu;
    JDesktopPane desktopPane;
    //Due to this reference to DesktopFrame desktop plugin needs swingpeers
    //todo abstract out this dependency in the future
    JNodeAwtContext desktopFrame;

/**
      * @see Runnable#run()
      */
    @Override
    public void run() {
        SwingUtilities.invokeLater(new Runnable() {
            public void run() {
                final ClassLoader cl = getClass().getClassLoader();
                final ExtensionPoint appsEP;
                if (cl instanceof PluginClassLoader) {
                    appsEP = ((PluginClassLoader) cl).getDeclaringPluginDescriptor().getExtensionPoint("apps");
                } else {
                    throw new AWTError("Need to be loaded using a plugin classloader");
                }
                Desktop.this.taskBar = new TaskBar(Desktop.this, appsEP);


                final JNodeToolkit tk = JNodeToolkit.getJNodeToolkit();
                desktopFrame = tk.getAwtContext();
                desktopPane = desktopFrame.getDesktop();
                final Container awtRoot = desktopFrame.getAwtRoot();

                if (desktopFrame instanceof JFrame) {
                    ((JFrame) desktopFrame).addWindowListener(new WindowAdapter() {
                        public void windowClosed(WindowEvent e) {
                            taskBar.clock.stop();
                        }
                    });
                }

                taskBar.startButton.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent event) {
                        if (taskBar.startMenu.isShowing()) {
                            taskBar.startMenu.setVisible(false);
                        } else {
                            Point p = taskBar.startButton.getLocationOnScreen();
                            int h = taskBar.startMenu.getPreferredSize().height;
                            taskBar.startMenu.show(desktopPane, 0, p.y - h);
                        }
                    }
                });


                taskBar.quitMI.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        taskBar.startMenu.setVisible(false);
                        JNodeToolkit.setExitAction(null);
                        JNodeToolkit.stopGui();
                    }
                });

                taskBar.haltMI.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        JNodeToolkit.setExitAction(new Runnable() {
                            public void run() {
                                VmSystem.halt(false);
                            }
                        });
                        JNodeToolkit.stopGui();
                    }
                });

                taskBar.restartMI.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        JNodeToolkit.setExitAction(new Runnable() {
                            public void run() {
                                VmSystem.halt(true);
                            }
                        });
                        JNodeToolkit.stopGui();
                    }
                });


                ActionListener desktopColorAction = new ActionListener() {
                    private JFrame frame;
                    private JColorChooser colorChooser;
                    private Color oldColor;

                    public void actionPerformed(ActionEvent e) {
                        //if (frame == null) {
                        frame = new JFrame("Desktop color");
                        colorChooser = new JColorChooser();
                        frame.add(colorChooser, BorderLayout.CENTER);
                        JButton ok = new JButton("OK");
                        ok.addActionListener(new ActionListener() {
                            public void actionPerformed(ActionEvent event) {
                                desktopPane.setBackground(colorChooser.getColor());
                                frame.setVisible(false);
                                frame.dispose();
                            }
                        });
                        JButton apply = new JButton("Apply");
                        apply.addActionListener(new ActionListener() {
                            public void actionPerformed(ActionEvent event) {
                                desktopPane.setBackground(colorChooser.getColor());
                            }
                        });
                        JButton cancel = new JButton("Cancel");
                        cancel.addActionListener(new ActionListener() {
                            public void actionPerformed(ActionEvent event) {
                                desktopPane.setBackground(oldColor);
                                frame.setVisible(false);
                                frame.dispose();
                            }
                        });
                        JPanel buttons = new JPanel();
                        buttons.add(ok);
                        buttons.add(apply);
                        buttons.add(cancel);
                        frame.add(buttons, BorderLayout.SOUTH);
                        //}

                        oldColor = desktopPane.getBackground();
                        colorChooser.setColor(oldColor);
                        // Pack to the chooser's preferred size: a
                        // fixed 500x400 frame clipped the RGB
                        // numeric fields at the right/bottom edges.
                        frame.pack();
                        Dimension ss = Toolkit.getDefaultToolkit().getScreenSize();
                        Dimension fs = frame.getSize();
                        int x = (ss.width - fs.width) / 2;
                        int y = (ss.height - fs.height) / 2;
                        frame.setVisible(true);
                        frame.setLocation(x, y);
                    }
                };
                taskBar.desktopColorMI.addActionListener(desktopColorAction);

                awtRoot.removeAll();
                awtRoot.setLayout(new BorderLayout());
                final int controlBarHeight = 36;
                final int w = awtRoot.getWidth();
                taskBar.setPreferredSize(new Dimension(w, controlBarHeight));
                awtRoot.add(taskBar, BorderLayout.SOUTH);
                awtRoot.add(desktopPane, BorderLayout.CENTER);

                // Desktop background colour comes from DesktopFrame
                // (active L&F's Desktop.background, or the user's saved
                // colour); do not hardcode the Metal theme brown here,
                // it flashed brown on Nimbus startup.
                desktopPane.setOpaque(true);

                awtRoot.invalidate();
                awtRoot.repaint();

                // Update desktopmanager
                desktopPane.setDesktopManager(new DesktopManagerImpl());
                desktopPane.addContainerListener(new DesktopContainerListener());

                desktopMenu = new JPopupMenu("Desktop settings");
                JMenuItem desktopColor = new JMenuItem("Desktop color");
                desktopColor.addActionListener(desktopColorAction);
                desktopMenu.add(desktopColor);

                for (JMenuItem item : taskBar.chgSizeMenuItem) {
                    desktopMenu.add(item);
                }

                desktopPane.addMouseListener(new MouseAdapter() {
                    public void mousePressed(MouseEvent event) {
                        if (event.getButton() == MouseEvent.BUTTON2) {
                            if (desktopMenu.isShowing()) {
                                desktopMenu.setVisible(false);
                            } else {
                                desktopMenu.show(desktopPane, event.getX(), event.getY());
                            }
                        }
                    }
                });

                // Update
                desktopPane.doLayout();
                desktopPane.repaint();
            }
        });
    }

    private class DesktopContainerListener implements ContainerListener {

        /**
         * @see java.awt.event.ContainerListener#componentAdded(java.awt.event.ContainerEvent)
         */
        public void componentAdded(ContainerEvent event) {
            final Component c = event.getChild();
            if (c instanceof JInternalFrame) {
                taskBar.windowBar.addFrame((JInternalFrame) c);
            }
        }

        /**
         * @see java.awt.event.ContainerListener#componentRemoved(java.awt.event.ContainerEvent)
         */
        public void componentRemoved(ContainerEvent event) {
            final Component c = event.getChild();
            if (c instanceof JInternalFrame) {
                taskBar.windowBar.removeFrame((JInternalFrame) c);
            }
        }
    }

    private class DesktopManagerImpl extends DefaultDesktopManager {
        private static final long serialVersionUID = 1L;

        @Override
        public void dragFrame(JComponent frame, int newX, int newY) {
            setBoundsForFrame(frame, newX, newY, frame.getWidth(), frame.getHeight());
        }

        /**
         * @see javax.swing.DesktopManager#deiconifyFrame(javax.swing.JInternalFrame)
         */
        public void deiconifyFrame(JInternalFrame frame) {
            final JDesktopPane p = frame.getDesktopPane();
            final JInternalFrame.JDesktopIcon icon = frame.getDesktopIcon();
            if (icon != null && icon.getParent() != null) {
                icon.getParent().remove(icon);
            }
            frame.setVisible(true);
            if (p != null) {
                p.setSelectedFrame(frame);
            }
        }

        /**
         * @see javax.swing.DesktopManager#iconifyFrame(javax.swing.JInternalFrame)
         */
        public void iconifyFrame(JInternalFrame frame) {
            // Show the frame's desktop icon (like
            // DefaultDesktopManager) but keep the frame itself in
            // the desktop pane: removing it (the default
            // behaviour) also removes its taskbar button via the
            // container listener, leaving the desktop icon (whose
            // double-click handler misses presses on its title
            // pane child) as the only restore path. Hiding alone
            // (the previous behaviour) left iconified windows
            // with no visible affordance on the desktop at all,
            // so iconify looked inert.
            final java.awt.Container c = frame.getParent();
            final JDesktopPane p = frame.getDesktopPane();
            if (c != null && p != null) {
                final JInternalFrame.JDesktopIcon icon = frame.getDesktopIcon();
                final Rectangle r = getBoundsForIconOf(frame);
                icon.setBounds(r.x, r.y, r.width, r.height);
                // Validate before adding, like
                // DefaultDesktopManager: in JNode's hw/lw mixing
                // an icon validated only after adding never paints.
                icon.revalidate();
                if (c instanceof javax.swing.JLayeredPane) {
                    final javax.swing.JLayeredPane lp = (javax.swing.JLayeredPane) c;
                    lp.putLayer(icon, lp.getLayer(frame));
                }
                // Hide the frame before showing the icon:
                // JInternalFrame.hide() also hides the desktop
                // icon when iconified, so hiding after adding
                // would undo the icon again.
                frame.setVisible(false);
                c.add(icon);
                // Double-click on the icon must restore the frame.
                // The icon UI's own mouse handler sits on the
                // JDesktopIcon, but presses land on its title pane
                // child (which does not deiconify on double-click),
                // so install the gesture there ourselves, once.
                if (icon.getClientProperty("jnode.iconDblClick") == null) {
                    icon.putClientProperty("jnode.iconDblClick", Boolean.TRUE);
                    installIconDoubleClick(icon, frame);
                }
                icon.setVisible(true);
                c.repaint(r.x, r.y, r.width, r.height);
            } else {
                frame.setVisible(false);
            }
            if ((p != null) && (p.getSelectedFrame() == frame)) {
                p.setSelectedFrame(null);
            }
        }
    }

        private void installIconDoubleClick(java.awt.Component comp, final JInternalFrame frame) {
            if (comp.getClass().getName().indexOf("TitlePane") >= 0) {
                comp.addMouseListener(new java.awt.event.MouseAdapter() {
                    public void mouseClicked(java.awt.event.MouseEvent e) {
                        if (e.getClickCount() >= 2 && frame.isIcon()) {
                            try {
                                frame.setIcon(false);
                            } catch (java.beans.PropertyVetoException ex) {
                                //ignore
                            }
                        }
                    }
                });
            }
            if (comp instanceof java.awt.Container) {
                for (java.awt.Component child : ((java.awt.Container) comp).getComponents()) {
                    installIconDoubleClick(child, frame);
                }
            }
        }

    void enableBackgroundImage(boolean b) {
        if (b) desktopFrame.setBackgroundImage(loadImage("JNode_logo_trans.png"));
        else desktopFrame.setBackgroundImage(null);
        desktopPane.repaint();
    }

    static BufferedImage loadImage(String img) {
        try {
            return ImageIO.read(new URL("plugin:org.jnode.desktop!/" + img).openStream());
        } catch (Throwable ex) {
            log.error("Error loading desktop background.", ex);
        }
        return null;
    }
}
