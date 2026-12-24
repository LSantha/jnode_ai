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
import java.awt.Checkbox;
import java.awt.CheckboxGroup;
import java.awt.event.ActionEvent;
import java.awt.event.ItemEvent;
import java.awt.peer.CheckboxPeer;
import javax.swing.JCheckBox;

/**
 * AWT checkbox peer implemented as a {@link javax.swing.JCheckBox}.
 */
final class SwingCheckboxPeer extends SwingComponentPeer<Checkbox, SwingCheckBox> implements CheckboxPeer {

    //
    // Construction
    //

    public SwingCheckboxPeer(SwingToolkit toolkit, Checkbox checkBox) {
        super(toolkit, checkBox, new SwingCheckBox(checkBox));
        final SwingCheckBox jcb = peerComponent;
        peerComponent.setPeer(this);
        SwingToolkit.add(checkBox, jcb);
        SwingToolkit.copyAwtProperties(checkBox, jcb);
        jcb.setText(checkBox.getLabel());
        peerComponent.setSelected(checkBox.getState());

    }


    public void setCheckboxGroup(CheckboxGroup g) {

    }

    private boolean peerSetState = false;

    public void setState(boolean state) {
        if (!peerSetState)
            peerComponent.setSelected(state);
    }

    void peerSetState(boolean state) {
        try {
            peerSetState = true;
            targetComponent.setState(state);
        } finally {
            peerSetState = false;
        }
    }

    public void setLabel(String label) {
        peerComponent.setText(label);
    }
}

final class SwingCheckBox extends JCheckBox implements ISwingPeer<Checkbox> {
    private static final long serialVersionUID = 1L;
    private final Checkbox awtComponent;
    private SwingCheckboxPeer peer;

    public SwingCheckBox(Checkbox awtComponent) {
        this.awtComponent = awtComponent;
    }

    // See SwingButton: track the AWT target's focus from the
    // forwarded FocusEvents and paint the focus rect ourselves;
    // the L&F painting keyed off isFocusOwner() never triggers
    // because simulated AWT focus never reaches this component.
    private boolean awtFocused;

    // Appearance cache - see SwingButton: Nimbus checkbox
    // paints pay the same Synth painter machinery per paint.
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
        appendUiColor(sb, "CheckBox.background");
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
            g2.drawRect(1, 1, getWidth() - 3, getHeight() - 3);
            g2.setStroke(old);
        }
    }

    public void setPeer(SwingCheckboxPeer peer) {
        this.peer = peer;
    }

    /**
     * @see org.jnode.awt.swingpeers.ISwingPeer#getAWTComponent()
     */
    public Checkbox getAWTComponent() {
        return awtComponent;
    }

    @Override
    protected void fireActionPerformed(ActionEvent event) {
        super.fireActionPerformed(event);
        awtComponent.dispatchEvent(new ActionEvent(awtComponent, ActionEvent.ACTION_PERFORMED, getActionCommand()));
    }

    @Override
    protected void fireItemStateChanged(ItemEvent event) {
        super.fireItemStateChanged(event);
        // Update the AWT state first: listeners querying getState()
        // from the item event must see the new state, not the old one.
        peer.peerSetState(isSelected());
        awtComponent.dispatchEvent(SwingToolkit.convertEvent(event, awtComponent));
    }

    /**
     * Pass an event onto the AWT component.
     *
     * @see java.awt.Component#processEvent(java.awt.AWTEvent)
     */
    protected final void processEvent(AWTEvent event) {
        awtComponent.dispatchEvent(SwingToolkit.convertEvent(event, awtComponent));
    }

    // See SwingButton.processFocusEvent.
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
     * @param event the AWT event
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
