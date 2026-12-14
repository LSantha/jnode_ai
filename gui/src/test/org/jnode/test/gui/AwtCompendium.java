/*
 * $Id$
 *
 * Copyright (C) 2003-2015 JNode.org
 *
 * This library is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 2.1 of the License, or (at your option) any later
 * version.
 *
 * This library is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A BASIS OF ANY WARRANTY, WITHOUT
 * WARRANTIES OR FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with this library; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Boston, MA 02110-1301 USA.
 */

package org.jnode.test.gui;

import java.awt.BorderLayout;
import java.awt.Button;
import java.awt.Canvas;
import java.awt.CardLayout;
import java.awt.Checkbox;
import java.awt.CheckboxGroup;
import java.awt.CheckboxMenuItem;
import java.awt.Choice;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FileDialog;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Image;
import java.awt.Insets;
import java.awt.Label;
import java.awt.List;
import java.awt.Menu;
import java.awt.MenuBar;
import java.awt.MenuItem;
import java.awt.Panel;
import java.awt.Point;
import java.awt.PopupMenu;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.ScrollPane;
import java.awt.Scrollbar;
import java.awt.SystemColor;
import java.awt.TextArea;
import java.awt.TextField;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.AdjustmentEvent;
import java.awt.event.AdjustmentListener;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.event.ItemEvent;
import java.awt.event.ItemListener;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.event.MouseMotionAdapter;
import java.awt.event.MouseWheelEvent;
import java.awt.event.MouseWheelListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.MemoryImageSource;
import java.util.Random;

/**
 * AWT Compendium: a single comprehensive test application exercising
 * every java.awt component, layout manager and frame type, in the
 * enabled and disabled states, with the behaviours that should work.
 *
 * Navigation: pick a category in the list on the left; the panel on
 * the right switches to it. Every demo writes its events to the log
 * at the bottom of the window, so a tester can see exactly what
 * fired. Labels at the top of each panel say what to check.
 *
 * This application is intended to eventually replace the older
 * individual AWT demos/tests (AWTDemo, AWTTest, ...).
 */
@SuppressWarnings("serial")
public class AwtCompendium extends Frame {

    // ---- shared event log -------------------------------------------------

    private static TextArea eventLog;

    static void log(String s) {
        if (eventLog != null) {
            eventLog.append(s + "\n");
            // keep the newest lines visible
            eventLog.setCaretPosition(eventLog.getText().length());
        }
        System.out.println("[AwtCompendium] " + s);
    }

    // ---- small factories ---------------------------------------------------

    static Label lbl(String text) {
        return new Label(text);
    }

    static Label lbl(String text, int alignment) {
        return new Label(text, alignment);
    }

    /** BorderLayout panel with a bold title label at the north. */
    static Panel titled(String title, Component body) {
        Panel p = new Panel(new BorderLayout(4, 4));
        Label t = new Label(title);
        t.setFont(new Font("Dialog", Font.BOLD, 13));
        p.add(t, "North");
        if (body != null) {
            p.add(body, "Center");
        }
        return p;
    }

    /** Stack of description labels (what to check on this panel). */
    static Panel desc(String... lines) {
        Panel p = new Panel(new GridLayout(0, 1));
        for (int i = 0; i < lines.length; i++) {
            Label l = new Label(lines[i]);
            l.setFont(new Font("Dialog", Font.ITALIC, 11));
            p.add(l);
        }
        return p;
    }

    /** Button whose action is logged (plus the given listener). */
    static Button btn(String text, ActionListener extra) {
        final Button b = new Button(text);
        final String label = text;
        b.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                log("button: " + label);
            }
        });
        if (extra != null) {
            b.addActionListener(extra);
        }
        return b;
    }

    static Panel bgPanel(Color bg) {
        Panel p = new Panel();
        p.setBackground(bg);
        return p;
    }

    // ---- main ---------------------------------------------------------------

    public static void main(String[] args) {
        // Build and show on the EDT: launched from the start menu
        // the caller is a loader thread, and constructing/showing
        // the frame there races EDT painting/layout.
        java.awt.EventQueue.invokeLater(new Runnable() {
            public void run() {
                // Single instance: repeated launches (menu clicks,
                // serial resends) raise the existing window instead
                // of stacking duplicates.
                Frame[] frames = Frame.getFrames();
                for (int i = 0; i < frames.length; i++) {
                    if (frames[i] instanceof AwtCompendium) {
                        frames[i].setVisible(true);
                        frames[i].toFront();
                        return;
                    }
                }
                new AwtCompendium();
            }
        });
    }

    private Frame frame;

    private final CardLayout cards = new CardLayout();
    private final Panel cardPanel = new Panel(cards);
    private final List navList = new List(10);

    public AwtCompendium() {
        super("AWT Compendium");
        frame = this;
        setLayout(new BorderLayout(6, 6));

        // Categories, in list order. Card names must match exactly.
        final String[] cats = {
            "Welcome", "Labels", "Buttons", "Checkboxes", "Choice",
            "Lists", "TextFields", "TextAreas", "ScrollBars & ScrollPane",
            "Canvas & Drawing", "Images", "Layout: Flow & Border",
            "Layout: Grid & GridBag", "Layout: Card",
            "Composite Form (GridBag)", "Windows & Dialogs", "Menus",
            "Mouse & Keyboard", "Focus", "Fonts & Colors",
            "Cursors & Toolkit", "Panels & Containers"
        };
        for (int i = 0; i < cats.length; i++) {
            navList.add(cats[i]);
        }

        cardPanel.add(welcomePanel(), cats[0]);
        cardPanel.add(labelsPanel(), cats[1]);
        cardPanel.add(buttonsPanel(), cats[2]);
        cardPanel.add(checkboxesPanel(), cats[3]);
        cardPanel.add(choicePanel(), cats[4]);
        cardPanel.add(listsPanel(), cats[5]);
        cardPanel.add(textFieldsPanel(), cats[6]);
        cardPanel.add(textAreasPanel(), cats[7]);
        cardPanel.add(scrollPanel(), cats[8]);
        cardPanel.add(canvasPanel(), cats[9]);
        cardPanel.add(imagesPanel(), cats[10]);
        cardPanel.add(flowBorderPanel(), cats[11]);
        cardPanel.add(gridGridBagPanel(), cats[12]);
        cardPanel.add(cardLayoutPanel(), cats[13]);
        cardPanel.add(formPanel(), cats[14]);
        cardPanel.add(windowsPanel(), cats[15]);
        cardPanel.add(menusPanel(), cats[16]);
        cardPanel.add(mouseKeyboardPanel(), cats[17]);
        cardPanel.add(focusPanel(), cats[18]);
        cardPanel.add(fontsColorsPanel(), cats[19]);
        cardPanel.add(cursorsToolkitPanel(), cats[20]);
        cardPanel.add(panelsPanel(), cats[21]);

        navList.addItemListener(new ItemListener() {
            public void itemStateChanged(ItemEvent e) {
                if (e.getStateChange() == ItemEvent.SELECTED) {
                    // The item event's payload is not portable: the
                    // JNode peer sends the item String, the stock
                    // JDK GTK peer (e.g. JDK 21 on Linux) sends the
                    // selected Integer index. Casting blindly threw
                    // ClassCastException on the host JVM before the
                    // card switch/log below could run - the row
                    // highlighted but nothing ever happened.
                    final Object item = e.getItem();
                    String name = null;
                    if (item instanceof Integer) {
                        final int idx = ((Integer) item).intValue();
                        if (idx >= 0 && idx < cats.length) {
                            name = cats[idx];
                        }
                    } else if (item instanceof String) {
                        name = (String) item;
                    }
                    if (name != null) {
                        cards.show(cardPanel, name);
                        log("category: " + name);
                    }
                }
            }
        });
        navList.select(0);

        Panel west = new Panel(new BorderLayout(4, 4));
        Label navTitle = new Label("Categories - click to navigate");
        navTitle.setFont(new Font("Dialog", Font.BOLD, 12));
        west.add(navTitle, "North");
        west.add(navList, "Center");
        add(west, "West");
        add(cardPanel, "Center");

        // Shared event log across the bottom.
        eventLog = new TextArea("", 5, 80, TextArea.SCROLLBARS_VERTICAL_ONLY);
        eventLog.setEditable(false);
        Panel logPanel = new Panel(new BorderLayout(4, 4));
        Label logTitle = new Label("Event log");
        logTitle.setFont(new Font("Dialog", Font.BOLD, 12));
        logPanel.add(logTitle, "North");
        logPanel.add(eventLog, "Center");
        Button clear = btn("Clear", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                eventLog.setText("");
            }
        });
        Panel clearEast = new Panel();
        clearEast.add(clear);
        logPanel.add(clearEast, "East");
        add(logPanel, "South");

        // Frame menu bar (also a small menu demo).
        MenuBar menuBar = new MenuBar();
        Menu fileMenu = new Menu("File");
        MenuItem exitItem = new MenuItem("Exit");
        exitItem.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                dispose();
            }
        });
        fileMenu.add(exitItem);
        menuBar.add(fileMenu);
        Menu helpMenu = new Menu("Help");
        MenuItem aboutItem = new MenuItem("About AWT Compendium");
        final Frame self = this;
        aboutItem.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                Dialog d = new Dialog(self, "About AWT Compendium", true);
                d.setLayout(new FlowLayout());
                d.add(new Label("AWT component compendium - see the Welcome panel."));
                Button ok = btn("OK", null);
                final Dialog dd = d;
                ok.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent ev) {
                        dd.setVisible(false);
                        dd.dispose();
                    }
                });
                d.add(ok);
                d.pack();
                d.setVisible(true);
            }
        });
        helpMenu.add(aboutItem);
        menuBar.add(helpMenu);
        setMenuBar(menuBar);

        addWindowListener(new WindowAdapter() {
            public void windowClosing(WindowEvent e) {
                log("window closing -> dispose");
                dispose();
            }
            public void windowIconified(WindowEvent e) {
                log("window iconified");
            }
            public void windowDeiconified(WindowEvent e) {
                log("window deiconified");
            }
        });

        setSize(780, 560);
        setLocation(10, 8);
        setVisible(true);
        log("AWT Compendium ready - pick a category on the left");
    }

    // ---- panels -------------------------------------------------------------

    private Panel welcomePanel() {
        Panel body = new Panel(new BorderLayout(6, 6));
        Label title = new Label("AWT Compendium");
        title.setFont(new Font("Dialog", Font.BOLD, 22));
        body.add(title, "North");
        Panel lines = new Panel(new GridLayout(0, 1));
        String[] text = {
            "This application showcases every java.awt component, layout",
            "manager and frame type, in enabled and disabled states, with",
            "the behaviours a tester should be able to observe.",
            "",
            "How to use:",
            "  1. Click a category in the list on the left.",
            "  2. Read the italic description at the top of the panel:",
            "     it says exactly what to check.",
            "  3. Interact with the controls and watch the event log",
            "     at the bottom of this window.",
            "  4. Resize the window: layouts, scrollbars, canvases and",
            "     images must repaint correctly at any size.",
            "  5. Try disabling controls, modal and non-modal dialogs,",
            "     FileDialog open/save, menus, and iconify/restore.",
            "",
            "Components covered: Label, Button, Checkbox (+group), Choice,",
            "List, TextField, TextArea, Scrollbar, ScrollPane, Canvas,",
            "Panel, Frame, Dialog, FileDialog, Window, MenuBar, Menu,",
            "MenuItem, CheckboxMenuItem, PopupMenu.",
            "Layout managers: FlowLayout, BorderLayout, GridLayout,",
            "CardLayout, GridBagLayout.",
            "",
            "Tip: every panel's description is the test script for that",
            "panel. If something does not behave as described, that is",
            "the bug - note the category, the action and the log line."
        };
        for (int i = 0; i < text.length; i++) {
            lines.add(lbl(text[i]));
        }
        body.add(lines, "Center");
        return titled("Welcome - start here", body);
    }

    private Panel labelsPanel() {
        Panel body = new Panel(new BorderLayout(6, 6));
        body.add(desc(
            "Check: LEFT/CENTER/RIGHT alignment, fonts (plain/bold/italic),",
            "colours, disabled state, and long text in a narrow label."), "North");
        Panel grid = new Panel(new GridLayout(0, 2, 8, 4));
        grid.add(lbl("Left aligned (default):"));
        grid.add(lbl("LEFT", Label.LEFT));
        grid.add(lbl("Center aligned:"));
        grid.add(lbl("CENTER", Label.CENTER));
        grid.add(lbl("Right aligned:"));
        grid.add(lbl("RIGHT", Label.RIGHT));
        Label bold = lbl("Bold 14pt");
        bold.setFont(new Font("Serif", Font.BOLD, 14));
        grid.add(lbl("Bold serif:"));
        grid.add(bold);
        Label italic = lbl("Italic 14pt");
        italic.setFont(new Font("Serif", Font.ITALIC, 14));
        grid.add(lbl("Italic serif:"));
        grid.add(italic);
        Label colored = lbl("Red text on yellow background");
        colored.setForeground(Color.RED);
        colored.setBackground(Color.YELLOW);
        grid.add(lbl("Foreground/background colours:"));
        grid.add(colored);
        Label disabled = lbl("Disabled label (greyed)");
        disabled.setEnabled(false);
        grid.add(lbl("Disabled state:"));
        grid.add(disabled);
        grid.add(lbl("Very long label text that will not fit in the cell width given to it ->"));
        grid.add(lbl("short"));
        body.add(grid, "Center");
        return titled("Labels", body);
    }

    private Panel buttonsPanel() {
        Panel body = new Panel(new BorderLayout(6, 6));
        body.add(desc(
            "Check: click actions reach the log, keyboard focus + Space/Enter,",
            "disabled button does nothing, focus rectangle appears when tabbed to."), "North");
        Panel grid = new Panel(new GridLayout(0, 2, 8, 8));
        final Label counter = lbl("Clicks: 0");
        final int[] count = new int[1];
        grid.add(btn("Counter button", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                count[0]++;
                counter.setText("Clicks: " + count[0]);
            }
        }));
        grid.add(counter);
        Button dis = btn("Disabled button", null);
        dis.setEnabled(false);
        grid.add(dis);
        grid.add(lbl("(disabled button must be inert and greyed)"));
        Button bold = btn("Bold button", null);
        bold.setFont(new Font("Dialog", Font.BOLD, 16));
        grid.add(bold);
        Button small = btn("Small font button", null);
        small.setFont(new Font("Dialog", Font.PLAIN, 9));
        grid.add(small);
        grid.add(btn("Long label button that keeps going and going", null));
        grid.add(lbl("(long labels clip, they must not break layout)"));
        body.add(grid, "Center");
        return titled("Buttons", body);
    }

    private Panel checkboxesPanel() {
        Panel body = new Panel(new BorderLayout(6, 6));
        body.add(desc(
            "Check: toggling logs state changes, radio group allows exactly one,",
            "disabled box is inert, initial states are honoured."), "North");
        Panel left = new Panel(new GridLayout(0, 1, 4, 4));
        final Label state = lbl("standalone: state = false");
        Checkbox solo = new Checkbox("Standalone checkbox (initially off)");
        solo.addItemListener(new ItemListener() {
            public void itemStateChanged(ItemEvent e) {
                log("checkbox state: " + e.getStateChange());
                state.setText("standalone: " + ((Checkbox) e.getSource()).getState());
            }
        });
        left.add(solo);
        left.add(state);
        Checkbox on = new Checkbox("Initially on", true);
        left.add(on);
        Checkbox dis = new Checkbox("Disabled checkbox", true);
        dis.setEnabled(false);
        left.add(dis);
        Panel right = titled("Radio group (pick one)", null);
        Panel radios = new Panel(new GridLayout(0, 1, 4, 4));
        final CheckboxGroup group = new CheckboxGroup();
        String[] names = {"Red", "Green", "Blue"};
        for (int i = 0; i < names.length; i++) {
            Checkbox cb = new Checkbox(names[i], i == 1, group);
            final String n = names[i];
            cb.addItemListener(new ItemListener() {
                public void itemStateChanged(ItemEvent e) {
                    if (e.getStateChange() == ItemEvent.SELECTED) {
                        log("radio selected: " + n);
                    }
                }
            });
            radios.add(cb);
        }
        right.add(radios, "Center");
        Panel cols = new Panel(new GridLayout(1, 2, 8, 4));
        cols.add(left);
        cols.add(right);
        body.add(cols, "Center");
        return titled("Checkboxes", body);
    }

    private Panel choicePanel() {
        Panel body = new Panel(new BorderLayout(6, 6));
        body.add(desc(
            "Check: popup opens, arrow keys + click select, ItemEvent logs,",
            "add/remove at runtime, disabled choice cannot be opened."), "North");
        Panel grid = new Panel(new GridLayout(0, 2, 8, 8));
        final Choice choice = new Choice();
        choice.add("Alpha");
        choice.add("Beta");
        choice.add("Gamma");
        choice.add("Delta");
        choice.select("Beta");
        choice.addItemListener(new ItemListener() {
            public void itemStateChanged(ItemEvent e) {
                log("choice: " + e.getItem() + " selected="
                    + (e.getStateChange() == ItemEvent.SELECTED));
            }
        });
        grid.add(lbl("Choice (initially Beta):"));
        grid.add(choice);
        final Label sel = lbl("selected: Beta");
        Button showSel = btn("Show selected item", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                sel.setText("selected: " + choice.getSelectedItem()
                    + " (index " + choice.getSelectedIndex() + ")");
            }
        });
        grid.add(showSel);
        grid.add(sel);
        grid.add(btn("Add \"Zeta\"", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                choice.add("Zeta");
            }
        }));
        grid.add(btn("Remove selected", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                int i = choice.getSelectedIndex();
                if (i >= 0) {
                    choice.remove(choice.getSelectedItem());
                }
            }
        }));
        Choice dis = new Choice();
        dis.add("Disabled choice");
        dis.setEnabled(false);
        grid.add(lbl("Disabled choice:"));
        grid.add(dis);
        body.add(grid, "Center");
        return titled("Choice", body);
    }

    private Panel listsPanel() {
        Panel body = new Panel(new BorderLayout(6, 6));
        body.add(desc(
            "Check: single vs multiple selection, double-click action,",
            "add/remove/clear at runtime, keyboard arrows move selection."), "North");
        Panel cols = new Panel(new GridLayout(1, 2, 8, 6));
        final List single = new List(6, false);
        single.add("one");
        single.add("two");
        single.add("three");
        single.add("four");
        single.add("five");
        single.add("six");
        single.add("seven");
        single.add("eight");
        single.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                log("list (single) double-click on: " + single.getSelectedItem());
            }
        });
        single.addItemListener(new ItemListener() {
            public void itemStateChanged(ItemEvent e) {
                log("list (single) item: " + e.getItem());
            }
        });
        cols.add(titled("List - single selection", single));
        final List multi = new List(6, true);
        multi.add("red");
        multi.add("green");
        multi.add("blue");
        multi.add("yellow");
        multi.add("magenta");
        multi.add("cyan");
        multi.add("gray");
        multi.add("black");
        multi.addItemListener(new ItemListener() {
            public void itemStateChanged(ItemEvent e) {
                String[] sel = multi.getSelectedItems();
                StringBuilder sb = new StringBuilder("list (multiple) selected:");
                for (int i = 0; i < sel.length; i++) {
                    sb.append(' ').append(sel[i]);
                }
                log(sb.toString());
            }
        });
        cols.add(titled("List - multiple selection (Ctrl/Shift-click)", multi));
        body.add(cols, "Center");
        Panel south = new Panel(new FlowLayout(FlowLayout.LEFT));
        south.add(btn("Add to single", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                single.add("item-" + single.getItemCount());
            }
        }));
        south.add(btn("Remove selected (single)", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                int i = single.getSelectedIndex();
                if (i >= 0) {
                    single.remove(i);
                }
            }
        }));
        south.add(btn("Clear multiple", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                multi.removeAll();
            }
        }));
        body.add(south, "South");
        return titled("Lists", body);
    }

    private Panel textFieldsPanel() {
        Panel body = new Panel(new BorderLayout(6, 6));
        body.add(desc(
            "Check: typing reaches the field (click first for focus), Enter fires",
            "an action with the text, echo masking hides a password,",
            "non-editable and disabled fields behave, selection works."), "North");
        Panel grid = new Panel(new GridLayout(0, 2, 8, 8));
        grid.add(lbl("Normal (Enter logs the text):"));
        TextField normal = new TextField("type here, press Enter", 24);
        normal.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                log("textfield action: \"" + ((TextField) e.getSource()).getText() + "\"");
            }
        });
        grid.add(normal);
        grid.add(lbl("Password (echo '*') - getText still returns the real text:"));
        final TextField pwd = new TextField("secret123", 24);
        pwd.setEchoChar('*');
        pwd.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                log("password field text (real): \"" + pwd.getText() + "\"");
            }
        });
        grid.add(pwd);
        grid.add(lbl("Non-editable:"));
        TextField ro = new TextField("you cannot type in me", 24);
        ro.setEditable(false);
        grid.add(ro);
        grid.add(lbl("Disabled:"));
        TextField dis = new TextField("disabled field", 24);
        dis.setEnabled(false);
        grid.add(dis);
        grid.add(lbl("Pre-selected text (selectAll on focus is NOT automatic; click + drag):"));
        TextField sel = new TextField("select some of this text", 24);
        sel.select(7, 11);
        grid.add(sel);
        // Live echo/enabled toggles for one field.
        final TextField live = new TextField("toggle me", 24);
        Checkbox echoBox = new Checkbox("Mask with '*'", false);
        echoBox.addItemListener(new ItemListener() {
            public void itemStateChanged(ItemEvent e) {
                live.setEchoChar(((Checkbox) e.getSource()).getState() ? '*' : '\0');
                log("echo char -> " + (((Checkbox) e.getSource()).getState() ? "'*'" : "none"));
            }
        });
        Checkbox enBox = new Checkbox("Enabled", true);
        enBox.addItemListener(new ItemListener() {
            public void itemStateChanged(ItemEvent e) {
                live.setEnabled(((Checkbox) e.getSource()).getState());
            }
        });
        Panel liveRow = new Panel(new FlowLayout(FlowLayout.LEFT));
        liveRow.add(echoBox);
        liveRow.add(enBox);
        grid.add(liveRow);
        grid.add(live);
        body.add(grid, "Center");
        return titled("TextFields", body);
    }

    private Panel textAreasPanel() {
        Panel body = new Panel(new BorderLayout(6, 6));
        body.add(desc(
            "Check: multiline typing, Enter inserts a newline, caret moves,",
            "scrollbars appear when text exceeds the area, append adds lines."), "North");
        final TextArea area = new TextArea("Line one\nLine two\nLine three\n"
            + "A long line that should wrap or scroll horizontally - keep typing "
            + "to the right and see what happens at the edge.", 6, 60,
            TextArea.SCROLLBARS_BOTH);
        Panel btns = new Panel(new FlowLayout(FlowLayout.LEFT));
        btns.add(btn("Append a line", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                area.append("Appended line\n");
            }
        }));
        btns.add(btn("Insert at caret", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                area.insert("[inserted] ", area.getCaretPosition());
                log("caret now at " + area.getCaretPosition());
            }
        }));
        btns.add(btn("Show caret position", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                log("caret position: " + area.getCaretPosition()
                    + ", rows=" + area.getRows() + ", cols=" + area.getColumns());
            }
        }));
        btns.add(btn("Select all", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                area.selectAll();
            }
        }));
        btns.add(btn("Clear", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                area.setText("");
            }
        }));
        body.add(area, "Center");
        body.add(btns, "South");
        return titled("TextAreas", body);
    }

    private Panel scrollPanel() {
        Panel body = new Panel(new BorderLayout(6, 6));
        body.add(desc(
            "Check: dragging thumbs and arrow clicks fire AdjustmentEvents (see log),",
            "values clamp to min/max, ScrollPane scrolls its content both ways."), "North");
        Panel top = new Panel(new GridLayout(1, 2, 8, 6));
        final Label vLabel = lbl("vertical scrollbar value: 50");
        Scrollbar vert = new Scrollbar(Scrollbar.VERTICAL, 50, 10, 0, 100);
        vert.addAdjustmentListener(new AdjustmentListener() {
            public void adjustmentValueChanged(AdjustmentEvent e) {
                vLabel.setText("vertical scrollbar value: " + e.getValue()
                    + " (" + (e.getAdjustmentType() == AdjustmentEvent.TRACK ? "track"
                    + ")" : "block/unit)"));
                log("adjustment: " + e.getAdjustable().getOrientation()
                    + " value=" + e.getValue() + " type=" + e.getAdjustmentType());
            }
        });
        Panel vBox = new Panel(new BorderLayout(4, 4));
        vBox.add(vLabel, "North");
        Panel vInner = new Panel(new BorderLayout(4, 4));
        vInner.add(vert, "East");
        vInner.add(lbl("Drag the vertical\nscrollbar ->"), "Center");
        vBox.add(vInner, "Center");
        top.add(titled("Scrollbar (vertical)", vBox));
        final Label hLabel = lbl("horizontal scrollbar value: 0");
        Scrollbar horiz = new Scrollbar(Scrollbar.HORIZONTAL, 0, 20, 0, 100);
        horiz.addAdjustmentListener(new AdjustmentListener() {
            public void adjustmentValueChanged(AdjustmentEvent e) {
                hLabel.setText("horizontal scrollbar value: " + e.getValue());
                log("adjustment: H value=" + e.getValue() + " type=" + e.getAdjustmentType());
            }
        });
        Panel hBox = new Panel(new BorderLayout(4, 4));
        hBox.add(hLabel, "North");
        hBox.add(horiz, "South");
        top.add(titled("Scrollbar (horizontal)", hBox));
        // Keep the scrollbar strip to a fixed height and give the
        // ScrollPane the remaining centre space.
        Panel topStrip = new Panel(new GridLayout(1, 1)) {
            public java.awt.Dimension getPreferredSize() {
                java.awt.Dimension d = super.getPreferredSize();
                d.height = 170;
                return d;
            }
        };
        topStrip.add(top);
        body.add(topStrip, "South");
        // ScrollPane with content larger than the viewport.
        Panel content = new Panel(new GridLayout(8, 4, 4, 4));
        for (int i = 0; i < 32; i++) {
            content.add(new Button("cell " + i));
        }
        ScrollPane sp = new ScrollPane(ScrollPane.SCROLLBARS_ALWAYS);
        sp.add(content);
        body.add(titled("ScrollPane (always show scrollbars) - scroll the grid", sp), "Center");
        return titled("ScrollBars & ScrollPane", body);
    }

    private Panel canvasPanel() {
        Panel body = new Panel(new BorderLayout(6, 6));
        body.add(desc(
            "Check: shapes/strings paint at any size, press-drag draws an XOR",
            "rubber band, mouse coordinates track, resize repaints correctly."), "North");
        final Label coords = lbl("mouse: -");
        final Canvas canvas = new Canvas() {
            int pressX = -1;
            int pressY = -1;
            int repaints = 0;
            public void paint(Graphics g) {
                repaints++;
                Dimension d = getSize();
                g.setColor(getBackground());
                g.fillRect(0, 0, d.width, d.height);
                g.setColor(Color.BLACK);
                g.drawString("Canvas paint #" + repaints + " size=" + d.width + "x" + d.height, 8, 16);
                g.setColor(Color.RED);
                g.drawRect(10, 24, 80, 40);
                g.fillRect(100, 24, 80, 40);
                g.setColor(Color.BLUE);
                g.drawOval(10, 74, 80, 40);
                g.setColor(Color.GREEN.darker());
                g.fillOval(100, 74, 80, 40);
                g.setColor(Color.MAGENTA);
                g.drawLine(10, 124, 180, 124);
                g.drawString("lines, rects, ovals, strings", 10, 140);
                g.setColor(Color.BLACK);
                g.draw3DRect(200, 24, 80, 40, true);
                g.fill3DRect(200, 74, 80, 40, false);
            }
            public void update(Graphics g) {
                paint(g);
            }
        };
        canvas.setBackground(Color.WHITE);
        canvas.addMouseListener(new MouseAdapter() {
            public void mousePressed(MouseEvent e) {
                coords.setText("pressed at " + e.getX() + "," + e.getY()
                    + " button=" + e.getButton() + " clickCount=" + e.getClickCount());
            }
            public void mouseReleased(MouseEvent e) {
                coords.setText("released at " + e.getX() + "," + e.getY());
                canvas.repaint();
            }
        });
        canvas.addMouseMotionListener(new MouseMotionAdapter() {
            public void mouseMoved(MouseEvent e) {
                coords.setText("mouse at " + e.getX() + "," + e.getY()
                    + " modifiers=" + e.getModifiers());
            }
            public void mouseDragged(MouseEvent e) {
                coords.setText("dragging at " + e.getX() + "," + e.getY());
            }
        });
        body.add(canvas, "Center");
        Panel south = new Panel(new BorderLayout(4, 4));
        south.add(coords, "Center");
        south.add(btn("Repaint canvas", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                canvas.repaint();
            }
        }), "East");
        body.add(south, "South");
        return titled("Canvas & Drawing", body);
    }

    private Panel imagesPanel() {
        Panel body = new Panel(new BorderLayout(6, 6));
        body.add(desc(
            "Check: generated image paints at 1x and scaled, regeneration",
            "repaints, resize keeps the image anchored at the origin."), "North");
        final int[] pixels = new int[64 * 64];
        final Random rnd = new Random(42);
        final Image[] img = new Image[1];
        final Runnable regen = new Runnable() {
            public void run() {
                for (int y = 0; y < 64; y++) {
                    for (int x = 0; x < 64; x++) {
                        int r = (x * 4) & 0xFF;
                        int g = (y * 4) & 0xFF;
                        int b = rnd.nextInt(256);
                        pixels[y * 64 + x] = (0xFF << 24) | (r << 16) | (g << 8) | b;
                    }
                }
                img[0] = Toolkit.getDefaultToolkit().createImage(
                    new MemoryImageSource(64, 64, pixels, 0, 64));
            }
        };
        regen.run();
        final Canvas canvas = new Canvas() {
            public void paint(Graphics g) {
                g.setColor(getBackground());
                g.fillRect(0, 0, getWidth(), getHeight());
                if (img[0] != null) {
                    g.drawImage(img[0], 10, 10, this);
                    g.drawImage(img[0], 90, 10, 128, 128, this);
                    g.drawImage(img[0], 230, 10, 256, 64, this);
                    g.setColor(Color.BLACK);
                    g.drawString("generated 64x64 image: 1x, scaled 2x, stretched", 10, 150);
                }
            }
            public void update(Graphics g) {
                paint(g);
            }
        };
        canvas.setBackground(Color.WHITE);
        canvas.addMouseListener(new MouseAdapter() {
            public void mouseClicked(MouseEvent e) {
                log("canvas clicked at " + e.getX() + "," + e.getY());
            }
        });
        body.add(canvas, "Center");
        body.add(btn("Regenerate image (random blue channel)", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                regen.run();
                canvas.repaint();
                log("image regenerated");
            }
        }), "South");
        return titled("Images (generated)", body);
    }

    private Panel flowBorderPanel() {
        Panel body = new Panel(new BorderLayout(6, 6));
        body.add(desc(
            "FlowLayout: components flow left-to-right and wrap; try the alignment",
            "choice and resize. BorderLayout: five regions; resize and see which",
            "regions stretch (CENTER) and which keep their preferred size."), "North");
        Panel flowBox = new Panel(new BorderLayout(4, 4));
        final Panel flow = new Panel(new FlowLayout(FlowLayout.CENTER, 8, 8));
        flow.setBackground(Color.LIGHT_GRAY);
        for (int i = 1; i <= 8; i++) {
            flow.add(new Button("F" + i));
        }
        flowBox.add(flow, "Center");
        final Choice align = new Choice();
        align.add("LEFT");
        align.add("CENTER");
        align.add("RIGHT");
        align.select("CENTER");
        align.addItemListener(new ItemListener() {
            public void itemStateChanged(ItemEvent e) {
                int a = FlowLayout.LEFT;
                String s = (String) e.getItem();
                if ("CENTER".equals(s)) {
                    a = FlowLayout.CENTER;
                } else if ("RIGHT".equals(s)) {
                    a = FlowLayout.RIGHT;
                }
                ((FlowLayout) flow.getLayout()).setAlignment(a);
                flow.doLayout();
                log("FlowLayout alignment -> " + s);
            }
        });
        Panel flowCtl = new Panel(new FlowLayout(FlowLayout.LEFT));
        flowCtl.add(lbl("alignment:"));
        flowCtl.add(align);
        flowBox.add(flowCtl, "South");
        Panel top = titled("FlowLayout", flowBox);
        Panel border = new Panel(new BorderLayout(4, 4));
        border.add(coloredLabel("NORTH", Color.ORANGE), "North");
        border.add(coloredLabel("SOUTH", Color.CYAN), "South");
        border.add(coloredLabel("EAST", Color.PINK), "East");
        border.add(coloredLabel("WEST", Color.GREEN), "West");
        Panel center = bgPanel(new Color(255, 255, 200));
        center.add(lbl("CENTER (stretches)"));
        border.add(center, "Center");
        Panel bottom = titled("BorderLayout (resize the window)", border);
        Panel cols = new Panel(new GridLayout(2, 1, 6, 6));
        cols.add(top);
        cols.add(bottom);
        body.add(cols, "Center");
        return titled("Layout: Flow & Border", body);
    }

    private Label coloredLabel(String text, Color bg) {
        Label l = new Label(text, Label.CENTER);
        l.setBackground(bg);
        return l;
    }

    private Panel gridGridBagPanel() {
        Panel body = new Panel(new BorderLayout(6, 6));
        body.add(desc(
            "GridLayout: equal cells for every component; rebuild it.",
            "GridBagLayout: constraints (gridx/gridy/span/weight/fill/insets) place",
            "and stretch components; resize the window to see weights work."), "North");
        final Panel gridPanel = new Panel(new GridLayout(2, 3, 6, 6));
        for (int i = 1; i <= 6; i++) {
            gridPanel.add(new Button("G" + i));
        }
        final Choice dims = new Choice();
        dims.add("2x3");
        dims.add("3x2");
        dims.add("1x6");
        dims.add("6x1");
        dims.select("2x3");
        dims.addItemListener(new ItemListener() {
            public void itemStateChanged(ItemEvent e) {
                String s = (String) e.getItem();
                int rows = s.charAt(0) - '0';
                int cols2 = s.charAt(2) - '0';
                ((GridLayout) gridPanel.getLayout()).setRows(rows);
                ((GridLayout) gridPanel.getLayout()).setColumns(cols2);
                gridPanel.doLayout();
                log("GridLayout -> " + s);
            }
        });
        Panel gridTop = titled("GridLayout (rebuild with the choice)", null);
        Panel gridCtl = new Panel(new FlowLayout(FlowLayout.LEFT));
        gridCtl.add(lbl("rows x cols:"));
        gridCtl.add(dims);
        gridTop.add(gridPanel, "Center");
        gridTop.add(gridCtl, "South");
        // GridBag demo.
        Panel bag = new Panel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 4, 4, 4);
        gbc.fill = GridBagConstraints.BOTH;
        gbc.gridx = 0; gbc.gridy = 0;
        bag.add(new Button("name field placeholder"), gbc);
        gbc.gridx = 1;
        bag.add(new Button("span placeholder ->"), gbc);
        gbc.gridx = 0; gbc.gridy = 1; gbc.gridwidth = 2;
        bag.add(new Button("wide cell spanning both columns"), gbc);
        gbc.gridwidth = 1; gbc.gridy = 2; gbc.weightx = 1.0;
        bag.add(new Button("weighted (stretches horizontally)"), gbc);
        gbc.gridx = 1; gbc.weightx = 0.0; gbc.fill = GridBagConstraints.NONE;
        bag.add(new Button("fixed"), gbc);
        Panel bagTop = titled("GridBagLayout (note insets, spans, weights, fill)", null);
        bagTop.add(bag, "Center");
        Panel cols = new Panel(new GridLayout(2, 1, 6, 6));
        cols.add(gridTop);
        cols.add(bagTop);
        body.add(cols, "Center");
        return titled("Layout: Grid & GridBag", body);
    }

    private Panel cardLayoutPanel() {
        Panel body = new Panel(new BorderLayout(6, 6));
        body.add(desc(
            "Check: Next/Previous/first/last switch cards; every card is the",
            "same size (the largest). This very panel switching is also CardLayout."), "North");
        final Panel cards = new Panel(new CardLayout());
        Color[] bgs = {Color.PINK, Color.CYAN, Color.ORANGE, new Color(180, 255, 180)};
        String[] names = {"Card 1 (pink)", "Card 2 (cyan)", "Card 3 (orange)", "Card 4 (green)"};
        for (int i = 0; i < names.length; i++) {
            Panel c = bgPanel(bgs[i]);
            c.setLayout(new BorderLayout());
            Label l = new Label(names[i], Label.CENTER);
            l.setFont(new Font("Dialog", Font.BOLD, 18));
            c.add(l, "Center");
            cards.add(c, names[i]);
        }
        Panel ctl = new Panel(new FlowLayout(FlowLayout.CENTER));
        final ActionListener nav = new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                CardLayout cl = (CardLayout) cards.getLayout();
                String cmd = e.getActionCommand();
                if ("Next".equals(cmd)) {
                    cl.next(cards);
                } else if ("Previous".equals(cmd)) {
                    cl.previous(cards);
                } else if ("First".equals(cmd)) {
                    cl.first(cards);
                } else if ("Last".equals(cmd)) {
                    cl.last(cards);
                }
                log("CardLayout -> " + cmd);
            }
        };
        ctl.add(btn("First", nav));
        ctl.add(btn("Previous", nav));
        ctl.add(btn("Next", nav));
        ctl.add(btn("Last", nav));
        body.add(cards, "Center");
        body.add(ctl, "South");
        return titled("Layout: CardLayout", body);
    }

    private Panel formPanel() {
        Panel body = new Panel(new BorderLayout(6, 6));
        body.add(desc(
            "A realistic form built with GridBagLayout. Check: Submit with empty",
            "required fields shows the error; with all fields filled it accepts.",
            "Tab order follows the visual order; Clear resets everything."), "North");
        Panel form = new Panel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 6, 4, 6);
        gbc.anchor = GridBagConstraints.EAST;
        final TextField nameF = new TextField(20);
        final TextField emailF = new TextField(20);
        final Choice gender = new Choice();
        gender.add("unspecified");
        gender.add("female");
        gender.add("male");
        final Checkbox subscribe = new Checkbox("Subscribe to the newsletter", true);
        final TextArea comment = new TextArea("", 3, 30);
        final Label message = lbl("");
        message.setForeground(Color.RED);
        gbc.gridx = 0; gbc.gridy = 0;
        form.add(lbl("Name *:"), gbc);
        gbc.gridx = 1; gbc.gridy = 0; gbc.anchor = GridBagConstraints.WEST;
        form.add(nameF, gbc);
        gbc.gridx = 0; gbc.gridy = 1; gbc.anchor = GridBagConstraints.EAST;
        form.add(lbl("Email *:"), gbc);
        gbc.gridx = 1; gbc.gridy = 1; gbc.anchor = GridBagConstraints.WEST;
        form.add(emailF, gbc);
        gbc.gridx = 0; gbc.gridy = 2; gbc.anchor = GridBagConstraints.EAST;
        form.add(lbl("Gender:"), gbc);
        gbc.gridx = 1; gbc.gridy = 2; gbc.anchor = GridBagConstraints.WEST;
        form.add(gender, gbc);
        gbc.gridx = 1; gbc.gridy = 3; gbc.anchor = GridBagConstraints.WEST;
        form.add(subscribe, gbc);
        gbc.gridx = 0; gbc.gridy = 4; gbc.anchor = GridBagConstraints.NORTHEAST;
        form.add(lbl("Comment:"), gbc);
        gbc.gridx = 1; gbc.gridy = 4; gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.BOTH;
        form.add(comment, gbc);
        gbc.fill = GridBagConstraints.NONE;
        Panel buttons = new Panel(new FlowLayout(FlowLayout.LEFT));
        buttons.add(btn("Submit", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                if (nameF.getText().trim().length() == 0
                        || emailF.getText().trim().length() == 0) {
                    message.setText("Name and Email are required.");
                    log("form rejected: missing required field");
                    return;
                }
                message.setForeground(new Color(0, 128, 0));
                message.setText("Accepted: " + nameF.getText() + " <" + emailF.getText()
                    + "> gender=" + gender.getSelectedItem()
                    + " subscribe=" + subscribe.getState());
                log("form accepted: " + nameF.getText());
            }
        }));
        buttons.add(btn("Clear", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                nameF.setText("");
                emailF.setText("");
                comment.setText("");
                subscribe.setState(true);
                gender.select(0);
                message.setText("");
                message.setForeground(Color.RED);
            }
        }));
        gbc.gridx = 1; gbc.gridy = 5; gbc.anchor = GridBagConstraints.WEST;
        form.add(buttons, gbc);
        gbc.gridx = 1; gbc.gridy = 6; gbc.anchor = GridBagConstraints.WEST;
        gbc.gridwidth = 2;
        form.add(message, gbc);
        body.add(form, "Center");
        return titled("Composite Form (GridBagLayout)", body);
    }

    private Panel windowsPanel() {
        Panel body = new Panel(new BorderLayout(6, 6));
        body.add(desc(
            "Check: modal dialog blocks its owner until dismissed; non-modal does",
            "not; nested modal stacks above its owner (cascaded); FileDialog",
            "open/save return a selection or null on cancel. Watch the log."), "North");
        final Frame self = frame;
        final Panel grid = new Panel(new GridLayout(0, 2, 8, 8));
        final Label result = lbl("no dialog shown yet");
        grid.add(btn("Modal dialog", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                result.setText("modal -> " + showDialog(self, true, false));
            }
        }));
        grid.add(btn("Non-modal dialog", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                result.setText("non-modal -> " + showDialog(self, false, false));
            }
        }));
        grid.add(btn("Nested modal dialog", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                result.setText("nested -> " + showDialog(self, true, true));
            }
        }));
        grid.add(btn("FileDialog (open)", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                FileDialog fd = new FileDialog(self, "Open a file", FileDialog.LOAD);
                fd.setVisible(true);
                result.setText("open -> dir=" + fd.getDirectory()
                    + " file=" + fd.getFile());
                fd.dispose();
            }
        }));
        grid.add(btn("FileDialog (save)", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                FileDialog fd = new FileDialog(self, "Save a file", FileDialog.SAVE);
                fd.setVisible(true);
                result.setText("save -> dir=" + fd.getDirectory()
                    + " file=" + fd.getFile());
                fd.dispose();
            }
        }));
        grid.add(result);
        grid.add(lbl("Frame types in play: this Frame, Dialog above,"));
        grid.add(lbl("FileDialog, and the plain Window behind Dialog."));
        body.add(grid, "Center");
        return titled("Windows & Dialogs", body);
    }

    private String showDialog(Frame owner, boolean modal, final boolean nested) {
        final Dialog d = new Dialog(owner, modal ? "Modal dialog" : "Dialog", modal);
        d.setLayout(new BorderLayout(6, 6));
        Panel mid = new Panel(new FlowLayout(FlowLayout.CENTER));
        final TextField tf = new TextField("type in the dialog", 18);
        mid.add(new Label("TextField in dialog:"));
        mid.add(tf);
        d.add(mid, "Center");
        final String[] answer = new String[] {"<dismissed>"};
        Panel south = new Panel(new FlowLayout(FlowLayout.CENTER));
        if (nested) {
            south.add(btn("Open nested dialog", new ActionListener() {
                public void actionPerformed(ActionEvent e) {
                    showDialog((Frame) d.getOwner(), true, false);
                }
            }));
        }
        Button ok = btn("OK", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                answer[0] = "OK text=\"" + tf.getText() + "\"";
                d.setVisible(false);
                d.dispose();
            }
        });
        Button cancel = btn("Cancel", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                answer[0] = "Cancel";
                d.setVisible(false);
                d.dispose();
            }
        });
        south.add(ok);
        south.add(cancel);
        d.add(south, "South");
        d.addWindowListener(new WindowAdapter() {
            public void windowClosing(WindowEvent e) {
                answer[0] = "closed via title bar";
                log("dialog closing via title bar");
            }
        });
        d.pack();
        // No explicit location: peer cascades (0,0) windows.
        d.setVisible(true);
        log("dialog returned: " + answer[0]);
        return answer[0];
    }

    private Panel menusPanel() {
        Panel body = new Panel(new BorderLayout(6, 6));
        body.add(desc(
            "Check: the frame MenuBar above (File > Exit, Help > About).",
            "PopupMenu: use the button, or right-click the panel; items can be",
            "enabled/disabled at runtime; CheckboxMenuItem toggles and logs."), "North");
        final Panel demoArea = new Panel(new FlowLayout(FlowLayout.CENTER));
        demoArea.setBackground(new Color(255, 255, 220));
        demoArea.add(lbl("Right-click here (or use the button) for a PopupMenu"));
        final PopupMenu popup = new PopupMenu("Demo popup");
        MenuItem i1 = new MenuItem("First item");
        i1.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                log("popup menu item: First item");
            }
        });
        final MenuItem i2 = new MenuItem("Second item (can be disabled)");
        i2.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                log("popup menu item: Second item");
            }
        });
        final CheckboxMenuItem i3 = new CheckboxMenuItem("Checkbox item", true);
        i3.addItemListener(new ItemListener() {
            public void itemStateChanged(ItemEvent e) {
                log("popup checkbox item -> " + i3.getState());
            }
        });
        Menu sub = new Menu("Submenu");
        MenuItem subItem = new MenuItem("Nested item");
        subItem.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                log("popup submenu item: Nested item");
            }
        });
        sub.add(subItem);
        popup.add(i1);
        popup.add(i2);
        popup.add(i3);
        popup.addSeparator();
        popup.add(sub);
        demoArea.add(popup);
        demoArea.addMouseListener(new MouseAdapter() {
            public void mousePressed(MouseEvent e) {
                if (e.isPopupTrigger()) {
                    popup.show(e.getComponent(), e.getX(), e.getY());
                }
            }
            public void mouseReleased(MouseEvent e) {
                if (e.isPopupTrigger()) {
                    popup.show(e.getComponent(), e.getX(), e.getY());
                }
            }
        });
        body.add(demoArea, "Center");
        Panel south = new Panel(new FlowLayout(FlowLayout.LEFT));
        south.add(btn("Show popup at panel centre", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                popup.show(demoArea, demoArea.getWidth() / 2, demoArea.getHeight() / 2);
            }
        }));
        final Checkbox enableSecond = new Checkbox("Second item enabled", true);
        enableSecond.addItemListener(new ItemListener() {
            public void itemStateChanged(ItemEvent e) {
                i2.setEnabled(((Checkbox) e.getSource()).getState());
                log("second menu item enabled=" + i2.isEnabled());
            }
        });
        south.add(enableSecond);
        body.add(south, "South");
        return titled("Menus & PopupMenu", body);
    }

    private Panel mouseKeyboardPanel() {
        Panel body = new Panel(new BorderLayout(6, 6));
        body.add(desc(
            "Mouse: press/move/drag/wheel inside the canvas - type, coords, button,",
            "click count and modifiers are shown and logged (presses only).",
            "Keyboard: click the key panel to focus it, then type - keyCode,",
            "keyChar and modifiers are shown for pressed/typed/released."), "North");
        final Label mouseInfo = lbl("mouse: move over the canvas");
        final Canvas mouseCanvas = new Canvas() {
            public void paint(Graphics g) {
                g.setColor(Color.WHITE);
                g.fillRect(0, 0, getWidth(), getHeight());
                g.setColor(Color.BLACK);
                g.drawString("mouse events canvas - press, drag, wheel here", 10, 20);
                g.drawRect(4, 4, getWidth() - 8, getHeight() - 8);
            }
            public void update(Graphics g) {
                paint(g);
            }
        };
        mouseCanvas.setBackground(Color.WHITE);
        mouseCanvas.addMouseListener(new MouseAdapter() {
            public void mousePressed(MouseEvent e) {
                String s = "mouse pressed x=" + e.getX() + " y=" + e.getY()
                    + " button=" + e.getButton() + " clicks=" + e.getClickCount()
                    + " modifiers=" + e.getModifiers();
                mouseInfo.setText(s);
                log(s);
            }
            public void mouseReleased(MouseEvent e) {
                mouseInfo.setText("mouse released x=" + e.getX() + " y=" + e.getY());
            }
            public void mouseClicked(MouseEvent e) {
                log("mouse clicked x=" + e.getX() + " y=" + e.getY()
                    + " clicks=" + e.getClickCount());
            }
            public void mouseEntered(MouseEvent e) {
                mouseInfo.setText("mouse entered");
            }
            public void mouseExited(MouseEvent e) {
                mouseInfo.setText("mouse exited");
            }
        });
        mouseCanvas.addMouseMotionListener(new MouseMotionAdapter() {
            public void mouseMoved(MouseEvent e) {
                mouseInfo.setText("mouse moved x=" + e.getX() + " y=" + e.getY());
            }
            public void mouseDragged(MouseEvent e) {
                mouseInfo.setText("mouse dragged x=" + e.getX() + " y=" + e.getY());
            }
        });
        mouseCanvas.addMouseWheelListener(new MouseWheelListener() {
            public void mouseWheelMoved(MouseWheelEvent e) {
                String s = "mouse wheel notch=" + e.getWheelRotation()
                    + " at " + e.getX() + "," + e.getY();
                mouseInfo.setText(s);
                log(s);
            }
        });
        final Label keyInfo = lbl("keyboard: click the key panel, then type");
        final Canvas keyCanvas = new Canvas() {
            public void paint(Graphics g) {
                g.setColor(Color.WHITE);
                g.fillRect(0, 0, getWidth(), getHeight());
                g.setColor(Color.BLACK);
                g.drawString("keyboard events canvas - click to focus, then type", 10, 20);
                g.drawRect(4, 4, getWidth() - 8, getHeight() - 8);
            }
            public void update(Graphics g) {
                paint(g);
            }
        };
        keyCanvas.setBackground(Color.WHITE);
        keyCanvas.addMouseListener(new MouseAdapter() {
            public void mousePressed(MouseEvent e) {
                keyCanvas.requestFocusInWindow();
                keyInfo.setText("key panel focused - now type");
            }
        });
        keyCanvas.addKeyListener(new KeyListener() {
            public void keyPressed(KeyEvent e) {
                keyInfo.setText("key pressed code=" + e.getKeyCode()
                    + " char=" + (int) e.getKeyChar() + " modifiers=" + e.getModifiers());
                log("key pressed code=" + e.getKeyCode() + " char=" + (int) e.getKeyChar());
            }
            public void keyTyped(KeyEvent e) {
                keyInfo.setText("key typed char='" + e.getKeyChar() + "' (" + (int) e.getKeyChar() + ")");
            }
            public void keyReleased(KeyEvent e) {
                log("key released code=" + e.getKeyCode());
            }
        });
        keyCanvas.addFocusListener(new FocusListener() {
            public void focusGained(FocusEvent e) {
                log("key panel focus gained");
            }
            public void focusLost(FocusEvent e) {
                log("key panel focus lost");
            }
        });
        Panel cols = new Panel(new GridLayout(2, 1, 6, 6));
        Panel mouseBox = new Panel(new BorderLayout(4, 4));
        mouseBox.add(mouseCanvas, "Center");
        mouseBox.add(mouseInfo, "South");
        cols.add(titled("Mouse events", mouseBox));
        Panel keyBox = new Panel(new BorderLayout(4, 4));
        keyBox.add(keyCanvas, "Center");
        keyBox.add(keyInfo, "South");
        cols.add(titled("Keyboard events", keyBox));
        body.add(cols, "Center");
        return titled("Mouse & Keyboard", body);
    }

    private Panel focusPanel() {
        Panel body = new Panel(new BorderLayout(6, 6));
        body.add(desc(
            "Check: Tab/Shift-Tab walks the controls below in visual order, every",
            "stop logs focus gained/lost, mouse click focuses text fields.",
            "The label at the bottom always shows the current focus owner."), "North");
        final Label owner = lbl("focus owner: (none yet - Tab through the controls)");
        Panel grid = new Panel(new GridLayout(0, 2, 8, 8));
        FocusListener fl = new FocusListener() {
            public void focusGained(FocusEvent e) {
                owner.setText("focus owner: " + e.getComponent().getClass().getSimpleName()
                    + " \"" + compName(e.getComponent()) + "\"");
                log("focus gained: " + e.getComponent().getClass().getSimpleName());
            }
            public void focusLost(FocusEvent e) {
                log("focus lost: " + e.getComponent().getClass().getSimpleName());
            }
        };
        TextField f1 = new TextField("field 1 (Tab stop 1)", 18);
        Button b1 = new Button("button 2");
        TextField f2 = new TextField("field 3 (Tab stop 3)", 18);
        Checkbox c1 = new Checkbox("checkbox 4");
        Button b2 = new Button("button 5");
        TextField f3 = new TextField("field 6 (Tab stop 6)", 18);
        Component[] stops = {f1, b1, f2, c1, b2, f3};
        for (int i = 0; i < stops.length; i++) {
            stops[i].addFocusListener(fl);
        }
        grid.add(lbl("1:"));
        grid.add(f1);
        grid.add(lbl("2:"));
        grid.add(b1);
        grid.add(lbl("3:"));
        grid.add(f2);
        grid.add(lbl("4:"));
        grid.add(c1);
        grid.add(lbl("5:"));
        grid.add(b2);
        grid.add(lbl("6:"));
        grid.add(f3);
        body.add(grid, "Center");
        body.add(owner, "South");
        return titled("Focus & Keyboard Traversal", body);
    }

    private String compName(Component c) {
        if (c instanceof TextField) {
            return ((TextField) c).getText();
        }
        if (c instanceof Button) {
            return ((Button) c).getLabel();
        }
        if (c instanceof Checkbox) {
            return ((Checkbox) c).getLabel();
        }
        return "";
    }

    private Panel fontsColorsPanel() {
        Panel body = new Panel(new BorderLayout(6, 6));
        body.add(desc(
            "Check: family/style/size matrix renders, SystemColor swatches show",
            "the platform colours (some legitimately match the background),",
            "foreground/background choices apply to the preview live."), "North");
        Panel cols = new Panel(new GridLayout(1, 2, 8, 6));
        Panel fonts = new Panel(new GridLayout(0, 1, 4, 4));
        String[] families = {"Dialog", "Serif", "SansSerif", "Monospaced"};
        int[] styles = {Font.PLAIN, Font.BOLD, Font.ITALIC, Font.BOLD | Font.ITALIC};
        String[] styleNames = {"plain", "bold", "italic", "bold-italic"};
        for (int i = 0; i < families.length; i++) {
            for (int j = 0; j < styles.length; j++) {
                Label l = new Label(families[i] + " " + styleNames[j] + " 14pt");
                l.setFont(new Font(families[i], styles[j], 14));
                fonts.add(l);
            }
        }
        Label sized = new Label("Dialog bold at 8 / 12 / 18 / 28 pt - 8pt");
        sized.setFont(new Font("Dialog", Font.BOLD, 8));
        fonts.add(sized);
        Label s12 = new Label("Dialog bold at 12pt");
        s12.setFont(new Font("Dialog", Font.BOLD, 12));
        fonts.add(s12);
        Label s18 = new Label("Dialog bold at 18pt");
        s18.setFont(new Font("Dialog", Font.BOLD, 18));
        fonts.add(s18);
        Label s28 = new Label("Dialog bold at 28pt");
        s28.setFont(new Font("Dialog", Font.BOLD, 28));
        fonts.add(s28);
        ScrollPane fontsPane = new ScrollPane(ScrollPane.SCROLLBARS_AS_NEEDED);
        fontsPane.add(fonts);
        cols.add(titled("Fonts", fontsPane));
        // Colors: system colours + live preview.
        Panel colorBox = new Panel(new BorderLayout(4, 4));
        Panel sys = new Panel(new GridLayout(0, 1, 4, 2));
        Color[] sysColors = {
            SystemColor.window, SystemColor.windowText, SystemColor.control,
            SystemColor.controlText, SystemColor.info, SystemColor.infoText,
            SystemColor.menu, SystemColor.menuText, SystemColor.text,
            SystemColor.textText, SystemColor.textHighlight,
            SystemColor.textHighlightText, SystemColor.desktop,
            SystemColor.activeCaption, SystemColor.inactiveCaption
        };
        String[] sysNames = {
            "window", "windowText", "control", "controlText", "info",
            "infoText", "menu", "menuText", "text", "textText",
            "textHighlight", "textHighlightText", "desktop",
            "activeCaption", "inactiveCaption"
        };
        for (int i = 0; i < sysColors.length; i++) {
            Label l = new Label("SystemColor." + sysNames[i]);
            l.setForeground(sysColors[i]);
            l.setBackground(SystemColor.window);
            sys.add(l);
        }
        ScrollPane sysPane = new ScrollPane(ScrollPane.SCROLLBARS_AS_NEEDED);
        sysPane.add(sys);
        colorBox.add(sysPane, "Center");
        final Label preview = new Label("Preview text", Label.CENTER);
        preview.setFont(new Font("Dialog", Font.BOLD, 16));
        final Choice fgChoice = new Choice();
        fgChoice.add("black");
        fgChoice.add("red");
        fgChoice.add("blue");
        fgChoice.add("white");
        final Choice bgChoice = new Choice();
        bgChoice.add("white");
        bgChoice.add("yellow");
        bgChoice.add("light gray");
        bgChoice.add("black");
        fgChoice.addItemListener(new ItemListener() {
            public void itemStateChanged(ItemEvent e) {
                preview.setForeground(colorNamed((String) e.getItem()));
            }
        });
        bgChoice.addItemListener(new ItemListener() {
            public void itemStateChanged(ItemEvent e) {
                preview.setBackground(colorNamed((String) e.getItem()));
            }
        });
        Panel ctl = new Panel(new FlowLayout(FlowLayout.LEFT));
        ctl.add(lbl("fg:"));
        ctl.add(fgChoice);
        ctl.add(lbl("bg:"));
        ctl.add(bgChoice);
        Panel previewBox = new Panel(new BorderLayout(4, 4));
        previewBox.add(preview, "Center");
        previewBox.add(ctl, "South");
        preview.setBackground(Color.WHITE);
        colorBox.add(titled("Live foreground/background preview", previewBox), "South");
        cols.add(titled("Colors (SystemColor + preview)", colorBox));
        body.add(cols, "Center");
        return titled("Fonts & Colors", body);
    }

    private Color colorNamed(String name) {
        if ("red".equals(name)) {
            return Color.RED;
        }
        if ("blue".equals(name)) {
            return Color.BLUE;
        }
        if ("white".equals(name)) {
            return Color.WHITE;
        }
        if ("yellow".equals(name)) {
            return Color.YELLOW;
        }
        if ("light gray".equals(name)) {
            return Color.LIGHT_GRAY;
        }
        if ("black".equals(name)) {
            return Color.BLACK;
        }
        return Color.BLACK;
    }

    private Panel cursorsToolkitPanel() {
        Panel body = new Panel(new BorderLayout(6, 6));
        body.add(desc(
            "Check: choosing a cursor changes the panel cursor immediately;",
            "beep is audible/visible in the log; screen info matches the VM",
            "configuration; clipboard copy/paste round-trips; Robot reads the",
            "pixel colour at the current mouse position (move, then click)."), "North");
        Panel grid = new Panel(new GridLayout(0, 2, 8, 8));
        final Panel cursorPanel = bgPanel(new Color(230, 240, 255));
        cursorPanel.add(lbl("cursor target panel - hover me"));
        final Choice cursorChoice = new Choice();
        final int[] cursorIds = {
            Cursor.DEFAULT_CURSOR, Cursor.CROSSHAIR_CURSOR, Cursor.TEXT_CURSOR,
            Cursor.WAIT_CURSOR, Cursor.HAND_CURSOR, Cursor.MOVE_CURSOR,
            Cursor.N_RESIZE_CURSOR, Cursor.S_RESIZE_CURSOR, Cursor.E_RESIZE_CURSOR,
            Cursor.W_RESIZE_CURSOR, Cursor.NE_RESIZE_CURSOR, Cursor.NW_RESIZE_CURSOR,
            Cursor.SE_RESIZE_CURSOR, Cursor.SW_RESIZE_CURSOR
        };
        final String[] cursorNames = {
            "DEFAULT", "CROSSHAIR", "TEXT", "WAIT", "HAND", "MOVE",
            "N_RESIZE", "S_RESIZE", "E_RESIZE", "W_RESIZE",
            "NE_RESIZE", "NW_RESIZE", "SE_RESIZE", "SW_RESIZE"
        };
        for (int i = 0; i < cursorNames.length; i++) {
            cursorChoice.add(cursorNames[i]);
        }
        cursorChoice.addItemListener(new ItemListener() {
            public void itemStateChanged(ItemEvent e) {
                int i = cursorChoice.getSelectedIndex();
                cursorPanel.setCursor(Cursor.getPredefinedCursor(cursorIds[i]));
                log("cursor -> " + cursorNames[i]);
            }
        });
        grid.add(lbl("Panel cursor:"));
        grid.add(cursorChoice);
        grid.add(cursorPanel);
        grid.add(lbl("(hover the panel at left after choosing)"));
        grid.add(btn("Beep (Toolkit.beep)", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                Toolkit.getDefaultToolkit().beep();
            }
        }));
        grid.add(lbl("screen info below"));
        Dimension ss = Toolkit.getDefaultToolkit().getScreenSize();
        GraphicsDevice gd = GraphicsEnvironment.getLocalGraphicsEnvironment()
            .getDefaultScreenDevice();
        GraphicsConfiguration gc = gd.getDefaultConfiguration();
        Insets ins = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        Label info = lbl("screen=" + ss.width + "x" + ss.height
            + " resolution=" + Toolkit.getDefaultToolkit().getScreenResolution()
            + " dpi insets=" + ins.top + "," + ins.left + "," + ins.bottom + "," + ins.right);
        grid.add(info);
        final TextField clipField = new TextField("clipboard text", 18);
        grid.add(clipField);
        Panel clipBtns = new Panel(new FlowLayout(FlowLayout.LEFT));
        clipBtns.add(btn("Copy", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new StringSelection(clipField.getText()), null);
                log("clipboard set: \"" + clipField.getText() + "\"");
            }
        }));
        clipBtns.add(btn("Paste", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                try {
                    Object o = Toolkit.getDefaultToolkit().getSystemClipboard()
                        .getData(DataFlavor.stringFlavor);
                    clipField.setText(String.valueOf(o));
                    log("clipboard got: \"" + o + "\"");
                } catch (Exception ex) {
                    log("clipboard paste failed: " + ex);
                }
            }
        }));
        grid.add(clipBtns);
        final Label pixel = lbl("robot pixel: (move mouse, then click)");
        grid.add(btn("Read pixel at mouse (Robot)", new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                try {
                    Point p = java.awt.MouseInfo.getPointerInfo().getLocation();
                    Color c = new Robot().getPixelColor(p.x, p.y);
                    pixel.setText("pixel at " + p.x + "," + p.y + " = rgb("
                        + c.getRed() + "," + c.getGreen() + "," + c.getBlue() + ")");
                    log("robot pixel " + p.x + "," + p.y + " -> " + c);
                } catch (Exception ex) {
                    pixel.setText("robot failed: " + ex);
                    log("robot failed: " + ex);
                }
            }
        }));
        grid.add(pixel);
        body.add(grid, "Center");
        return titled("Cursors & Toolkit", body);
    }

    private Panel panelsPanel() {
        Panel body = new Panel(new BorderLayout(6, 6));
        body.add(desc(
            "Check: nested panels with different backgrounds/layouts render in the",
            "right places; disabling a container disables its children; a",
            "ScrollPane inside panels scrolls; resize keeps everything aligned."), "North");
        Panel outer = new Panel(new BorderLayout(6, 6));
        outer.setBackground(new Color(255, 220, 220));
        Panel north = bgPanel(new Color(255, 180, 180));
        north.add(lbl("Outer BorderLayout - NORTH (pink)"));
        outer.add(north, "North");
        Panel nested = new Panel(new GridLayout(2, 2, 6, 6));
        nested.setBackground(new Color(220, 240, 255));
        String[] labels = {"cell A", "cell B", "cell C", "cell D"};
        for (int i = 0; i < labels.length; i++) {
            Panel cell = bgPanel(new Color(200 + i * 10, 220, 200));
            cell.add(lbl(labels[i]));
            nested.add(cell);
        }
        outer.add(nested, "Center");
        Panel south = new Panel(new FlowLayout(FlowLayout.LEFT));
        south.setBackground(new Color(220, 255, 220));
        final Checkbox disableBox = new Checkbox("Enabled", true);
        final Button innerBtn = new Button("inner button");
        final TextField innerText = new TextField("inner field", 14);
        disableBox.addItemListener(new ItemListener() {
            public void itemStateChanged(ItemEvent e) {
                boolean on = ((Checkbox) e.getSource()).getState();
                innerBtn.setEnabled(on);
                innerText.setEnabled(on);
                log("inner controls enabled=" + on);
            }
        });
        south.add(disableBox);
        south.add(innerBtn);
        south.add(innerText);
        outer.add(south, "South");
        body.add(outer, "Center");
        return titled("Panels & Containers (nesting + enable propagation)", body);
    }
}
