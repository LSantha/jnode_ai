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
 * or FITNESS FOR A BASIS OF ANY WARRANTY, WITHOUT WARRANTIES OR
 * IMPLIED WARRANTIES OF MERCHANTABILITY or FITNESS FOR A PARTICULAR
 * PURPOSE. See the GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this library; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin Street, Boston, MA 02110-1301, USA.
 */

package org.jnode.awt.swingpeers;

import java.awt.BorderLayout;
import java.awt.Container;
import java.awt.FileDialog;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.peer.FileDialogPeer;
import java.io.File;
import java.io.FilenameFilter;
import javax.swing.JFileChooser;
import javax.swing.filechooser.FileFilter;

/**
 * FileDialog peer backed by a JFileChooser hosted in the dialog's
 * own peer window. Showing the chooser as a separate modal dialog
 * from inside peer.setVisible would run a nested modal pump while
 * Dialog's conditionalShow still holds the tree lock, freezing
 * every other thread that needs it (mouse driver, robotawt,
 * dump). Hosting the chooser in the peer window instead lets
 * Dialog's own modal pump dispatch to it (single pump), exactly
 * like a native peer window.
 */
final class SwingFileDialogPeer extends SwingDialogPeer implements FileDialogPeer {

    private String file;
    private String directory;
    private FilenameFilter filenameFilter;
    private JFileChooser chooser;

    public SwingFileDialogPeer(SwingToolkit toolkit, FileDialog target) {
        super(toolkit, target);
    }

    @Override
    public void setFile(String file) {
        this.file = file;
    }

    @Override
    public void setDirectory(String dir) {
        this.directory = dir;
    }

    @Override
    public void setFilenameFilter(FilenameFilter filter) {
        this.filenameFilter = filter;
    }

    @Override
    public void setVisible(boolean visible) {
        final FileDialog fd = (FileDialog) targetComponent;
        if (!visible) {
            if (chooser != null) {
                fd.remove(chooser);
            }
            super.setVisible(false);
            return;
        }
        if (chooser == null) {
            chooser = new JFileChooser();
            chooser.addActionListener(new ActionListener() {
                public void actionPerformed(ActionEvent e) {
                    if (JFileChooser.APPROVE_SELECTION.equals(e.getActionCommand())) {
                        final File sel = chooser.getSelectedFile();
                        if (sel != null) {
                            fd.setFile(sel.getName());
                            final String p = sel.getParent();
                            fd.setDirectory(p == null ? null
                                    : (p.endsWith(File.separator) ? p : p + File.separator));
                        } else {
                            fd.setFile(null);
                        }
                    } else {
                        fd.setFile(null);
                    }
                    fd.setVisible(false);
                }
            });
        }
        chooser.setDialogType(fd.getMode() == FileDialog.SAVE
                ? JFileChooser.SAVE_DIALOG : JFileChooser.OPEN_DIALOG);
        if (directory != null) {
            chooser.setCurrentDirectory(new File(directory));
        }
        if (file != null) {
            chooser.setSelectedFile(directory != null
                    ? new File(directory, file) : new File(file));
        } else {
            chooser.setSelectedFile(null);
        }
        if (filenameFilter != null) {
            final FilenameFilter filter = filenameFilter;
            chooser.setFileFilter(new FileFilter() {
                public boolean accept(File f) {
                    return f.isDirectory()
                            || filter.accept(f.getParentFile(), f.getName());
                }

                public String getDescription() {
                    return "";
                }
            });
        } else {
            chooser.setFileFilter(null);
        }
        if (chooser.getParent() == fd) {
            fd.remove(chooser);
        }
        fd.add(chooser);
        final java.awt.Dimension pref = chooser.getPreferredSize();
        chooser.setBounds(0, 0, pref.width, pref.height);
        fd.setSize(chooser.getPreferredSize());
        super.setVisible(true);
    }
}
