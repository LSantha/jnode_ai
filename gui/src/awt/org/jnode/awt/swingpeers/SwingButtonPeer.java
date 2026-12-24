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
import java.awt.Button;
import java.awt.event.ActionEvent;
import java.awt.event.ItemEvent;
import java.awt.peer.ButtonPeer;
import javax.swing.JButton;

/**
 * AWT button peer implemented as a {@link javax.swing.JButton}.
 */

final class SwingButtonPeer extends SwingComponentPeer<Button, SwingButton> implements ButtonPeer {

    /**
     * Initialize this instance.
     */
    public SwingButtonPeer(SwingToolkit toolkit, Button button) {
        super(toolkit, button, new SwingButton(button));
        SwingToolkit.add(button, peerComponent);
        SwingToolkit.copyAwtProperties(button, peerComponent);
        peerComponent.setText(button.getLabel());
    }

    public void setLabel(String label) {
        peerComponent.setText(label);
    }
}


final class SwingButton extends JButton implements ISwingPeer<Button> {
    private static final long serialVersionUID = 1L;
    private final Button awtComponent;

    /**
     * Initialize this instance.
     *
     * @param awtComponent
     */
    public SwingButton(Button awtComponent) {
        this.awtComponent = awtComponent;
    }

    // AWT focus in this peer stack is simulated on the target
    // (the KFM owner is the AWT Button, never this peer
    // component), so L&F focus painting keyed off
    // isFocusOwner() never triggered - keyboard-focused buttons
    // showed no focus indication at all. Track the target's
    // focus state from the forwarded FocusEvents and paint the
    // focus rect ourselves. (Overriding isFocusOwner() to call
    // the target during every paint broke startup painting.)
    private boolean awtFocused;

    // Appearance cache: a Nimbus button paint costs ~5ms even
    // for a 10x10 clip (Synth delegate lookups + ~18 painter
    // slice blits), vs ~0.2ms for Metal. The rendered result
    // depends only on (state, text, font, colours, size, L&F),
    // so render once per distinct state and blit afterwards.
    // A small multi-entry cache keeps hover/pressed/focused
    // variants simultaneously (hover in/out does not thrash).
    private final java.util.Map<String, java.awt.image.BufferedImage> paintCache =
        new java.util.LinkedHashMap<String, java.awt.image.BufferedImage>(4, 0.75f, true) {
            private static final long serialVersionUID = 1L;
            protected boolean removeEldestEntry(
                    java.util.Map.Entry<String, java.awt.image.BufferedImage> eldest) {
                return size() > 6;
            }
        };
    private boolean paintingCache;

    private static void appendNum(StringBuilder sb, long v) {
        if (v == 0) {
            sb.append('0');
            return;
        }
        if (v < 0) {
            sb.append('-');
            v = -v;
        }
        char[] buf = new char[20];
        int pos = buf.length;
        while (v > 0) {
            buf[--pos] = (char) ('0' + (int) (v % 10));
            v /= 10;
        }
        sb.append(buf, pos, buf.length - pos);
    }

    private static void appendUiColor(StringBuilder sb, String key) {
        java.awt.Color c = javax.swing.UIManager.getColor(key);
        appendNum(sb, (c == null) ? 0 : c.getRGB());
        sb.append(';');
    }

    private String paintCacheKey() {
        final StringBuilder sb = new StringBuilder(128);
        final javax.swing.ButtonModel m = getModel();
        sb.append(getText()).append(';');
        appendNum(sb, m.isPressed() ? 1 : 0);
        appendNum(sb, m.isArmed() ? 1 : 0);
        appendNum(sb, m.isRollover() ? 1 : 0);
        appendNum(sb, m.isSelected() ? 1 : 0);
        appendNum(sb, awtFocused ? 1 : 0);
        appendNum(sb, isEnabled() ? 1 : 0);
        sb.append(';');
        java.awt.Font f = getFont();
        sb.append(f == null ? "" : f.getFontName()).append(';');
        appendNum(sb, (f == null) ? 0 : f.getStyle());
        appendNum(sb, (f == null) ? 0 : f.getSize());
        sb.append(';');
        appendNum(sb, (getForeground() == null) ? 0 : getForeground().getRGB());
        appendNum(sb, (getBackground() == null) ? 0 : getBackground().getRGB());
        sb.append(';');
        appendNum(sb, System.identityHashCode(getIcon()));
        appendNum(sb, getWidth());
        appendNum(sb, getHeight());
        sb.append(';');
        sb.append(javax.swing.UIManager.getLookAndFeel().getClass().getName()).append(';');
        appendUiColor(sb, "control");
        appendUiColor(sb, "text");
        appendUiColor(sb, "nimbusBase");
        appendUiColor(sb, "Button.background");
        return sb.toString();
    }

    public void paint(java.awt.Graphics g) {
        final int w = getWidth();
        final int h = getHeight();
        if ((paintingCache) || (w <= 0) || (h <= 0) || ((long) w * h > 262144)
                || (g instanceof java.awt.PrintGraphics)) {
            paintUncached(g);
            return;
        }
        final String key = paintCacheKey();
        java.awt.image.BufferedImage img;
        synchronized (paintCache) {
            img = paintCache.get(key);
        }
        if (img == null) {
            img = new java.awt.image.BufferedImage(w, h,
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
            final java.awt.Graphics cg = img.createGraphics();
            try {
                paintingCache = true;
                paint(cg);
            } finally {
                paintingCache = false;
                cg.dispose();
            }
            synchronized (paintCache) {
                paintCache.put(key, img);
            }
        }
        g.drawImage(img, 0, 0, null);
    }

    private void paintUncached(java.awt.Graphics g) {
        super.paint(g);
        if (awtFocused) {
            final java.awt.Graphics2D g2 = (java.awt.Graphics2D) g;
            final java.awt.Stroke old = g2.getStroke();
            g2.setStroke(new java.awt.BasicStroke(1f,
                java.awt.BasicStroke.CAP_BUTT, java.awt.BasicStroke.JOIN_BEVEL,
                0f, new float[] {2f, 2f}, 0f));
            g2.setColor(java.awt.Color.BLACK);
            g2.drawRect(2, 2, getWidth() - 5, getHeight() - 5);
            g2.setStroke(old);
        }
    }

    @Override
    protected void fireActionPerformed(ActionEvent event) {
        super.fireActionPerformed(event);
        // The Swing event's command is the button model's, which is null
        // here (the peer sets the text after construction); the AWT
        // event must carry the AWT button's action command instead.
        awtComponent.dispatchEvent(new ActionEvent(awtComponent, event.getID(),
            awtComponent.getActionCommand(), event.getWhen(),
            event.getModifiers()));
    }

    @Override
    protected void fireItemStateChanged(ItemEvent event) {
        super.fireItemStateChanged(event);
        awtComponent.dispatchEvent(SwingToolkit.convertEvent(event, awtComponent));
    }

    /**
     * @see org.jnode.awt.swingpeers.ISwingPeer#getAWTComponent()
     */
    public Button getAWTComponent() {
        return awtComponent;
    }

    /**
     * Pass an event onto the AWT component.
     *
     * @see java.awt.Component#processEvent(java.awt.AWTEvent)
     */
    protected final void processEvent(AWTEvent event) {
        awtComponent.dispatchEvent(SwingToolkit.convertEvent(event, awtComponent));
    }

    // FocusEvents reach this component through
    // Component.processEvent's type dispatch (processAWTEvent's
    // super call bypasses the processEvent override above), so
    // track the target's focus state here.
    protected void processFocusEvent(java.awt.event.FocusEvent event) {
        super.processFocusEvent(event);
        final boolean gained = event.getID() == java.awt.event.FocusEvent.FOCUS_GAINED;
        if (gained != awtFocused) {
            awtFocused = gained;
            repaint();
        }
    }

    /**
     * Process an event within this swingpeer
     *
     * @param event
     */
    public final void processAWTEvent(AWTEvent event) {
        super.processEvent(event);
    }

    /**
     * @see org.jnode.awt.swingpeers.ISwingPeer#validatePeerOnly()
     */
    public final void validatePeerOnly() {
        super.validate();
    }
}
