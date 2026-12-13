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
import java.awt.TextField;
import java.awt.peer.TextFieldPeer;
import javax.swing.JTextField;
import javax.swing.text.BadLocationException;
import javax.swing.text.PlainDocument;

/**
 * AWT text field peer implemented as a {@link javax.swing.JTextField}.
 */

final class SwingTextFieldPeer extends
    SwingTextComponentPeer<TextField, SwingTextField> implements
    TextFieldPeer {

    //
    // Construction
    //

    public SwingTextFieldPeer(SwingToolkit toolkit, TextField textField) {
        super(toolkit, textField, new SwingTextField(textField));
        setText(textField.getText());
        peerComponent.setColumns(textField.getColumns());
        setEditable(textField.isEditable());
        // Apply state set on the component before the peer existed
        // (setEchoChar before addNotify would otherwise be lost).
        setEchoCharacter(textField.getEchoChar());
        setEnabled(textField.isEnabled());
    }

    /**
     * @see java.awt.peer.TextFieldPeer#getMinimumSize(int)
     */
    public Dimension getMinimumSize(int len) {
        return peerComponent.getMinimumSize();
    }

    /**
     * @see java.awt.peer.TextFieldPeer#getPreferredSize(int)
     */
    public Dimension getPreferredSize(int len) {
        return peerComponent.getPreferredSize();
    }

    /**
     * @see java.awt.peer.TextFieldPeer#minimumSize(int)
     */
    public Dimension minimumSize(int len) {
        return getMinimumSize(len);
    }

    /**
     * @see java.awt.peer.TextFieldPeer#preferredSize(int)
     */
    public Dimension preferredSize(int len) {
        return getPreferredSize(len);
    }

    /**
     * @see java.awt.peer.TextFieldPeer#setEchoChar(char)
     */
    public void setEchoChar(char echo_char) {
        setEchoCharacter(echo_char);
    }

    /**
     * @see java.awt.peer.TextFieldPeer#setEchoCharacter(char)
     */
    public void setEchoCharacter(char echo_char) {
        // This classlib's JTextField has no echo-char support, so
        // masking is done by the peer component's document (see
        // SwingTextField.MaskingDocument).
        ((SwingTextField.MaskingDocument) peerComponent.getDocument())
                .setEchoChar(echo_char);
        peerComponent.repaint();
    }

    @Override
    public String getText() {
        // Return the real text, not the masked rendering.
        return ((SwingTextField.MaskingDocument) peerComponent.getDocument())
                .getRealText();
    }

}

final class SwingTextField extends JTextField implements ISwingPeer<TextField> {
    private static final long serialVersionUID = 1L;
    private final TextField awtComponent;

    public SwingTextField(TextField awtComponent) {
        this.awtComponent = awtComponent;
        setDocument(new MaskingDocument());
    }

    /**
     * Document that masks its content on read when an echo char is
     * set (the classlib JTextField has no setEchoChar support).
     * The real text is stored unmodified; views paint via
     * getText(), so they see the mask, while getRealText() returns
     * the actual content for TextField.getText().
     */
    static final class MaskingDocument extends PlainDocument {
        private static final long serialVersionUID = 1L;
        private char echoChar;

        void setEchoChar(char c) {
            echoChar = c;
        }

        @Override
        public String getText(int offset, int length) throws BadLocationException {
            final String s = super.getText(offset, length);
            if (echoChar == 0) {
                return s;
            }
            final char[] masked = new char[s.length()];
            for (int i = 0; i < masked.length; i++) {
                masked[i] = echoChar;
            }
            return new String(masked);
        }

        @Override
        public void getText(int offset, int length,
                            javax.swing.text.Segment text)
                throws BadLocationException {
            // Views paint via Segment reads, bypassing the String
            // overload above: mask the copied segment in place.
            super.getText(offset, length, text);
            if (echoChar != 0) {
                for (int i = 0; i < text.count; i++) {
                    text.array[text.offset + i] = echoChar;
                }
            }
        }

        String getRealText() {
            try {
                return super.getText(0, getLength());
            } catch (BadLocationException ex) {
                return "";
            }
        }
    }

    /**
     * @see org.jnode.awt.swingpeers.ISwingPeer#getAWTComponent()
     */
    public TextField getAWTComponent() {
        return awtComponent;
    }

    /**
     * Pass an event onto the AWT component.
     *
     * @see java.awt.Component#processEvent(java.awt.AWTEvent)
     */
    protected final void processEvent(AWTEvent event) {
        // Let the JTextField handle the event itself first (mouse:
        // focus/caret; keys: insert/caret movement/Enter action);
        // forwarding alone left the AWT TextField unfocused and
        // untypeable. Then forward to the AWT component so its
        // listeners and state stay in sync.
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
            // Clicking the field must move keyboard focus to it:
            // the mouse path reaches the peer component directly,
            // bypassing the lightweight-dispatcher focus transfer
            // a native peer container would do, so without this the
            // focus owner stayed on the window and every key event
            // was delivered to the window instead of the field.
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
