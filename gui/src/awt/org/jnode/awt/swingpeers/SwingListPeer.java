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
import java.awt.List;
import java.awt.event.ItemEvent;
import java.awt.peer.ListPeer;
import javax.swing.AbstractListModel;
import javax.swing.JList;
import javax.swing.ListSelectionModel;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;

/**
 * AWT list peer implemented as a {@link javax.swing.JList}.
 *
 * @author Levente S\u00e1ntha
 */

final class SwingListPeer extends SwingComponentPeer<List, SwingList> implements ListPeer {

    //
    // Construction
    //

    // Selection last synchronised to the AWT component, and a guard
    // against feedback while the peer itself drives the JList
    // selection (programmatic List.select/deselect do not fire
    // ItemEvents; user selection changes in the JList do).
    private int[] syncedSelection = new int[0];
    private boolean syncing;

    public SwingListPeer(SwingToolkit toolkit, final List list) {
        super(toolkit, list, new SwingList(list));
        // Wrap in a scroll pane: an AWT List scrolls when items
        // exceed the visible rows, a bare JList cannot.
        SwingToolkit.add(list, new javax.swing.JScrollPane(peerComponent));
        SwingToolkit.copyAwtProperties(list, peerComponent);
        setMultipleMode(list.isMultipleMode());
        // Items (and a selection) may already exist before the peer
        // is created; the peer field is not assigned yet, so this
        // still reads the AWT component's own selection array.
        final int[] initial = list.getSelectedIndexes();
        syncing = true;
        for (int i = 0; i < initial.length; i++) {
            if (initial[i] >= 0 && initial[i] < list.getItemCount()) {
                peerComponent.addSelectionInterval(initial[i], initial[i]);
            }
        }
        syncing = false;
        syncedSelection = initial;
        peerComponent.addListSelectionListener(new ListSelectionListener() {
            public void valueChanged(ListSelectionEvent e) {
                if (syncing) {
                    return;
                }
                final int[] now = peerComponent.getSelectedIndices();
                fireSelectionDiff(syncedSelection, now);
                syncedSelection = now;
            }
        });
    }

    private void fireSelectionDiff(int[] before, int[] now) {
        for (int i = 0; i < before.length; i++) {
            if (!contains(now, before[i])) {
                fireItemEvent(before[i], false);
            }
        }
        for (int i = 0; i < now.length; i++) {
            if (!contains(before, now[i])) {
                fireItemEvent(now[i], true);
            }
        }
    }

    private static boolean contains(int[] a, int v) {
        for (int i = 0; i < a.length; i++) {
            if (a[i] == v) {
                return true;
            }
        }
        return false;
    }

    private void fireItemEvent(int index, boolean selected) {
        if (index < 0 || index >= targetComponent.getItemCount()) {
            return;
        }
        // Standard OpenJDK (XListPeer) payload for a List item
        // event is the affected row's Integer index, not the item
        // String (that is Choice's payload). Sending the String
        // made portable listeners - and this system's own test
        // apps running on a stock host JVM - fail with
        // ClassCastException on real clicks.
        targetComponent.dispatchEvent(new ItemEvent(targetComponent,
            ItemEvent.ITEM_STATE_CHANGED, Integer.valueOf(index),
            selected ? ItemEvent.SELECTED : ItemEvent.DESELECTED));
    }

    public void add(String item, int index) {
        peerComponent.model.fireAdded(index);
    }

    // Deprecated

    public void addItem(String item, int index) {
        add(item, index);
    }

    public void clear() {
        removeAll();
    }

    public void removeAll() {
        syncing = true;
        peerComponent.model.fireContents();
        syncing = false;
        syncedSelection = new int[0];
    }

    public int[] getSelectedIndexes() {
        return peerComponent.getSelectedIndices();
    }

    public void makeVisible(int index) {
        peerComponent.ensureIndexIsVisible(index);
    }

    public Dimension minimumSize(int rows) {
        peerComponent.setVisibleRowCount(rows);
        return getMinimumSize();
    }

    public Dimension preferredSize(int rows) {
        peerComponent.setVisibleRowCount(rows);
        return getPreferredSize();
    }

    public void select(int index) {
        if (index < 0 || index >= peerComponent.getModel().getSize()) {
            return;
        }
        syncing = true;
        if (targetComponent.isMultipleMode()) {
            peerComponent.addSelectionInterval(index, index);
        } else {
            peerComponent.setSelectedIndex(index);
        }
        syncing = false;
        syncedSelection = peerComponent.getSelectedIndices();
    }

    public void setMultipleMode(boolean b) {
        syncing = true;
        peerComponent.setSelectionMode(b
            ? ListSelectionModel.MULTIPLE_INTERVAL_SELECTION
            : ListSelectionModel.SINGLE_SELECTION);
        syncing = false;
        syncedSelection = peerComponent.getSelectedIndices();
    }

    public void setMultipleSelections(boolean v) {
        setMultipleMode(v);
    }

    public void delItems(int start_index, int end_index) {
        syncing = true;
        peerComponent.model.fireRemoved(start_index, end_index);
        syncing = false;
        syncedSelection = peerComponent.getSelectedIndices();
    }

    public void deselect(int index) {
        if (index < 0 || index >= peerComponent.getModel().getSize()) {
            return;
        }
        syncing = true;
        peerComponent.removeSelectionInterval(index, index);
        syncing = false;
        syncedSelection = peerComponent.getSelectedIndices();
    }

    public Dimension getMinimumSize(int s) {
        return getMinimumSize();
    }

    public Dimension getPreferredSize(int s) {
        return getPreferredSize();
    }


}

final class SwingList extends JList implements ISwingPeer<List> {
    private static final long serialVersionUID = 1L;
    private final List awtComponent;
    final Model model;

    public SwingList(List awtComponent) {
        this.awtComponent = awtComponent;
        this.model = new Model();
        setModel(model);
        setVisibleRowCount(awtComponent.getRows());
    }

    // Live model over the AWT component's items (the AWT List owns
    // the data; the peer only reports changes so the JList re-reads).
    final class Model extends AbstractListModel {
        private static final long serialVersionUID = 1L;

        public Object getElementAt(int idx) {
            return awtComponent.getItem(idx);
        }

        public int getSize() {
            return awtComponent.getItemCount();
        }

        void fireAdded(int index) {
            fireIntervalAdded(this, index, index);
        }

        void fireRemoved(int start, int end) {
            fireIntervalRemoved(this, start, end);
        }

        void fireContents() {
            fireContentsChanged(this, 0, Integer.MAX_VALUE);
        }
    }

    /**
     * @see org.jnode.awt.swingpeers.ISwingPeer#getAWTComponent()
     */
    public List getAWTComponent() {
        return awtComponent;
    }

    // The JList view is as tall as its full content (all items),
    // taller than the JScrollPane viewport. On some paint paths
    // (peer direct paint, viewport tile paint) the clip reaching
    // this component is its full bounds rather than the
    // viewport's, so every row painted - including the ones
    // below the viewport, over whatever is under the list (the
    // event log in the compendium). Intersect the clip with the
    // visible rect (this component's bounds intersected with all
    // ancestors, viewport included) on every paint.
    public void paint(java.awt.Graphics g) {
        final java.awt.Rectangle vr = getVisibleRect();
        final java.awt.Graphics cg = g.create();
        cg.clipRect(vr.x, vr.y, vr.width, vr.height);
        super.paint(cg);
        cg.dispose();
    }


    /**
     * Pass an event onto the AWT component.
     *
     * @see java.awt.Component#processEvent(java.awt.AWTEvent)
     */
    protected final void processEvent(AWTEvent event) {
        // Let the JList handle the event itself first (mouse
        // selection, arrow-key navigation); forwarding alone
        // left the JList unresponsive to keys. Then forward to
        // the AWT component for listener/state sync.
        super.processEvent(event);
        // Forward in the AWT component's coordinate space (the
        // peer and target origins differ by accumulated insets).
        final AWTEvent translated =
            SwingComponentPeer.translateMouseEvent(event, awtComponent);
        awtComponent.dispatchEvent(SwingToolkit.convertEvent(translated, awtComponent));
    }

    /**
     * Process an event within this swingpeer
     *
     * @param event
     */
    public final void processAWTEvent(AWTEvent event) {
        if (event.getID() == java.awt.event.MouseEvent.MOUSE_PRESSED) {
            // A click must also move keyboard focus to the list
            // (the mouse path reaches the peer component directly,
            // bypassing lightweight focus transfer), otherwise
            // arrow-key navigation never reaches the list.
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

