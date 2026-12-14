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
 
package org.jnode.awt.swingpeers;

import java.awt.AWTEvent;
import java.awt.Dimension;
import java.awt.TextArea;
import java.awt.peer.TextAreaPeer;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.ScrollPaneConstants;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;

/**
 * AWT text area peer implemented as a {@link javax.swing.JTextArea}.
 */

final class SwingTextAreaPeer extends
    SwingTextComponentPeer<TextArea, SwingTextArea> implements TextAreaPeer {

    //
    // Construction
    //

    public SwingTextAreaPeer(SwingToolkit toolkit, TextArea textArea) {
        super(toolkit, textArea, new SwingTextArea(textArea));

        switch (textArea.getScrollbarVisibility()) {
            case TextArea.SCROLLBARS_BOTH:
                SwingToolkit.add(textArea, new JScrollPane(peerComponent,
                    ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS,
                    ScrollPaneConstants.HORIZONTAL_SCROLLBAR_ALWAYS));
                break;
            case TextArea.SCROLLBARS_HORIZONTAL_ONLY:
                SwingToolkit.add(textArea, new JScrollPane(peerComponent,
                    ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER,
                    ScrollPaneConstants.HORIZONTAL_SCROLLBAR_ALWAYS));
                break;
            case TextArea.SCROLLBARS_VERTICAL_ONLY:
                SwingToolkit.add(textArea, new JScrollPane(peerComponent,
                    ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS,
                    ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER));
                break;
            case TextArea.SCROLLBARS_NONE:
                SwingToolkit.add(textArea, peerComponent);
                break;
        }

        final SwingTextArea jta = (SwingTextArea) peerComponent;
        SwingToolkit.copyAwtProperties(textArea, jta);
        setText(textArea.getText());
        jta.setRows(textArea.getRows());
        jta.setColumns(textArea.getColumns());
        setEditable(textArea.isEditable());
        setEnabled(textArea.isEnabled());
    }

    /**
     * @see java.awt.peer.TextAreaPeer#getMinimumSize(int, int)
     */
    public Dimension getMinimumSize(int rows, int cols) {
        return ((JTextArea) peerComponent).getMinimumSize();
    }

    /**
     * @see java.awt.peer.TextAreaPeer#getPreferredSize(int, int)
     */
    public Dimension getPreferredSize(int rows, int cols) {
        return ((JTextArea) peerComponent).getPreferredSize();
    }

    /**
     * @see java.awt.peer.TextAreaPeer#insert(java.lang.String, int)
     */
    public void insert(String text, int pos) {
        insertText(text, pos);
    }

    /**
     * @see java.awt.peer.TextAreaPeer#insertText(java.lang.String, int)
     */
    public void insertText(String text, int pos) {
        try {
            ((JTextArea) peerComponent).getDocument().insertString(pos, text, null);
        } catch (BadLocationException ex) {
            throw new RuntimeException(ex);
        }
    }

    /**
     * @see java.awt.peer.TextAreaPeer#minimumSize(int, int)
     */
    public Dimension minimumSize(int rows, int cols) {
        return getMinimumSize(rows, cols);
    }

    /**
     * @see java.awt.peer.TextAreaPeer#preferredSize(int, int)
     */
    public Dimension preferredSize(int rows, int cols) {
        return getPreferredSize(rows, cols);
    }

    /**
     * @see java.awt.peer.TextAreaPeer#replaceRange(java.lang.String, int, int)
     */
    public void replaceRange(String text, int start_pos, int end_pos) {
        replaceText(text, start_pos, end_pos);
    }

    /**
     * @see java.awt.peer.TextAreaPeer#replaceText(java.lang.String, int, int)
     */
    public void replaceText(String text, int start_pos, int end_pos) {
        try {
            final Document doc = ((JTextArea) peerComponent).getDocument();
            doc.remove(start_pos, end_pos - start_pos);
            doc.insertString(start_pos, text, null);
        } catch (BadLocationException ex) {
            throw new RuntimeException(ex);
        }
    }

}

final class SwingTextArea extends JTextArea implements ISwingPeer<TextArea> {
    private static final long serialVersionUID = 1L;
    private final TextArea awtComponent;

    public SwingTextArea(TextArea awtComponent) {
        this.awtComponent = awtComponent;
    }

    // The JTextArea view is sized to its full content (longest
    // line width, all lines height), taller/wider than the
    // JScrollPane viewport and the AWT bounds. On peer-direct
    // paint paths the clip reaching this component is its full
    // bounds, so clicking/focusing the area repainted the
    // whole content rectangle over whatever is right of and
    // below the AWT bounds (the compendium TextAreas page and
    // its event-log area). Intersect the clip with the visible
    // rect (bounds intersected with all ancestors, viewport
    // included) on every paint, as SwingList does.
    public void paint(java.awt.Graphics g) {
        final java.awt.Rectangle vr = getVisibleRect();
        final java.awt.Graphics cg = g.create();
        cg.clipRect(vr.x, vr.y, vr.width, vr.height);
        super.paint(cg);
        cg.dispose();
    }

    /**
     * @see org.jnode.awt.swingpeers.ISwingPeer#getAWTComponent()
     */
    public TextArea getAWTComponent() {
        return awtComponent;
    }

    /**
     * Pass an event onto the AWT component.
     *
     * @see java.awt.Component#processEvent(java.awt.AWTEvent)
     */
    protected final void processEvent(AWTEvent event) {
        // Let the JTextArea handle the event itself first (mouse:
        // focus/caret; keys: insert/caret movement); forwarding
        // alone left the AWT TextArea unfocused and untypeable.
        // Then forward to the AWT component for listener/state sync.
        super.processEvent(event);
        awtComponent.dispatchEvent(SwingToolkit.convertEvent(event, awtComponent));
    }

    /**
     * Process an event within this swingpeer
     *
     * @param event
     */
    public final void processAWTEvent(AWTEvent event) {
        if (event.getID() == java.awt.event.MouseEvent.MOUSE_PRESSED) {
            // See SwingTextField.processAWTEvent: a click must move
            // keyboard focus to the area, otherwise key events go
            // to the window and the area stays untypeable.
            awtComponent.requestFocusInWindow();
        }
        super.processEvent(event);
    }

    /**
     * @see org.jnode.awt.swingpeers.ISwingPeer#validatePeerOnly()
     */
    public final void validatePeerOnly() {
        super.validate();
    }
}
