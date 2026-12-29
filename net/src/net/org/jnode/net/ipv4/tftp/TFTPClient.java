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
 
package org.jnode.net.ipv4.tftp;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.PrintWriter;
import java.io.Reader;
import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * Console TFTP client.
 * Usage: TFTPClient [hostname [PUT/GET filename]]
 * 
 * @author markhale
 */
public class TFTPClient extends org.apache.commons.net.tftp.TFTPClient {

    public static final String CONNECT_CMD = "connect";
    public static final String PUT_CMD = "put";
    public static final String GET_CMD = "get";
    public static final String ASCII_CMD = "ascii";
    public static final String BINARY_CMD = "binary";
    public static final String TIMEOUT_CMD = "timeout";
    public static final String RETRIES_CMD = "retries";
    public static final String STATUS_CMD = "status";
    public static final String HELP_CMD = "help";
    public static final String QUIT_CMD = "quit";

    private static final long CLOSE_GRACE_MILLIS = 5000L;
    private static final long SOCKET_TIMEOUT_SLACK_MILLIS = 15000L;

    private BufferedReader br;
    private PrintWriter out;
    private InetAddress serverAddress;
    private int mode = BINARY_MODE;
    private boolean quit;
    private int timeoutBudgetSeconds;
    private volatile boolean timeoutExpired;

    private interface Transfer {
        int transfer() throws IOException;
    }


    public TFTPClient(PrintWriter out) {
        this.out = out;
    }

    public void setTimeoutBudgetSeconds(int seconds) {
        timeoutBudgetSeconds = seconds;
        if (seconds > 0) {
            setDefaultTimeout(seconds * 1000 + (int) SOCKET_TIMEOUT_SLACK_MILLIS);
        }
    }

    public int getTimeoutBudgetSeconds() {
        return timeoutBudgetSeconds;
    }

    private int runTransfer(Transfer transfer) throws IOException {
        if (timeoutBudgetSeconds <= 0) {
            return transfer.transfer();
        }
        final int[] result = new int[1];
        final IOException[] failure = new IOException[1];
        Thread worker = new Thread(new Runnable() {
            public void run() {
                try {
                    result[0] = transfer.transfer();
                } catch (IOException e) {
                    failure[0] = e;
                } catch (RuntimeException e) {
                    failure[0] = new IOException(e.getClass().getSimpleName() + ": " + e.getMessage());
                }
            }
        });
        worker.setDaemon(true);
        timeoutExpired = false;
        worker.start();
        try {
            worker.join(timeoutBudgetSeconds * 1000L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (worker.isAlive()) {
            timeoutExpired = true;
            close();
            try {
                worker.join(CLOSE_GRACE_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            throw new IOException("Connection timed out.");
        }
        if (failure[0] != null) {
            throw failure[0];
        }
        return result[0];
    }

    public void run(Reader in) throws IOException {
        // FIXME ... figure out to how to use JNode command argument parsing
        // (and completion) for our little TFTP interactive command syntax. 
        this.br = new BufferedReader(in);
        out.println("JNode TFTP Client");
        do {
            out.print("tftp> ");
            String line = br.readLine();
            if (line == null) {
                // EOF
                break;
            }
            executeCommand(line.trim().split("\\s+"));
        } while (!quit);
    }

    /**
     * High-level command API.
     * @return true on success.
     */
    public boolean executeCommand(String[] args) {
        if (args == null || args.length < 1) {
            return false;
        }

        boolean success = false;
        final String cmd = args[0];
        if (cmd.equals(CONNECT_CMD)) { // connect
            if (args.length < 2) {
                out.println("Please specify a host name.");
            } else {
                try {
                    // FIXME ... this is not "connecting"!!
                    serverAddress = InetAddress.getByName(args[1]);
                    serverAddress.getHostName(); // do DNS lookup
                    success = true;
                } catch (UnknownHostException ex) {
                    out.println("Unknown host " + args[1] + '.');
                }
            }
        } else if (cmd.equals(GET_CMD)) { // get
            if (serverAddress == null) {
                out.println("Not connected.");
            } else if (args.length < 2) {
                out.println("Please specify a file name.");
            } else {
                final String filename = args[1];
                try {
                    final FileOutputStream fileOut = new FileOutputStream(filename);
                    try {
                        open();
                        try {
                            int bytesTransferred = runTransfer(new Transfer() {
                                public int transfer() throws IOException {
                                    return receiveFile(filename, mode, fileOut, serverAddress);
                                }
                            });
                            out.println(bytesTransferred + " bytes transferred.");
                        } finally {
                            close();
                        }
                    } finally {
                        fileOut.close();
                    }
                    success = true;
                } catch (IOException ex) {
                    diagnose(ex, "Error transferring file");
                }
            }
        } else if (cmd.equals(PUT_CMD)) { // put
            if (serverAddress == null) {
                out.println("Not connected.");
            } else if (args.length < 2) {
                out.println("Please specify a file name.");
            } else {
                final String filename = args[1];
                try {
                    final FileInputStream fileIn = new FileInputStream(filename);
                    try {
                        open();
                        try {
                            runTransfer(new Transfer() {
                                public int transfer() throws IOException {
                                    sendFile(filename, mode, fileIn, serverAddress);
                                    return 0;
                                }
                            });
                        } finally {
                            close();
                        }
                    } finally {
                        fileIn.close();
                    }
                    success = true;
                } catch (IOException ex) {
                    diagnose(ex, "Error transferring file");
                }
            }
        } else if (cmd.equals(ASCII_CMD)) { // ascii
            mode = ASCII_MODE;
            success = true;
        } else if (cmd.equals(BINARY_CMD)) { // binary
            mode = BINARY_MODE;
            success = true;
        } else if (cmd.equals(TIMEOUT_CMD)) { // timeout
            if (args.length < 2) {
                out.println("Please specify a timeout value.");
            } else {
                try {
                    setDefaultTimeout(Integer.parseInt(args[1]));
                    success = true;
                } catch (NumberFormatException ex) {
                    out.println("Invalid timeout value.");
                }
            }
        } else if (cmd.equals(RETRIES_CMD)) { // retries
            if (args.length < 2) {
                out.println("Please specify a retries value.");
            } else {
                try {
                    setMaxTimeouts(Integer.parseInt(args[1]));
                    success = true;
                } catch (NumberFormatException ex) {
                    out.println("Invalid retries value.");
                }
            }
        } else if (cmd.equals(STATUS_CMD)) { // status
            if (serverAddress != null) {
                out.println("Connected to " + serverAddress.getHostName() + '.');
            } else {
                out.println("Not connected.");
            }
            if (mode == ASCII_MODE) {
                out.print("mode: ASCII");
            } else if (mode == BINARY_MODE) {
                out.print("mode: BINARY");
            }
            out.print("   timeout: " + (timeoutBudgetSeconds > 0
                    ? timeoutBudgetSeconds * 1000 : getDefaultTimeout()));
            out.println("   retries: " + getMaxTimeouts());
            success = true;
        } else if (cmd.equals(HELP_CMD)) { // help
            out.println(ASCII_CMD + " - set mode to ASCII");
            out.println(CONNECT_CMD + " - connect to a tftp server");
            out.println(BINARY_CMD + " - set mode to binary");
            out.println(GET_CMD + " - receive file");
            out.println(HELP_CMD + " - display this help");
            out.println(PUT_CMD + " - send file");
            out.println(QUIT_CMD + " - exit");
            out.println(RETRIES_CMD + " - set retries");
            out.println(STATUS_CMD + " - display current status");
            out.println(TIMEOUT_CMD + " - set timeout");
            success = true;
        } else if (cmd.equals(QUIT_CMD)) { // quit
            quit = true;
            success = true;
        } else {
            out.println("Unrecognised command.");
        }
        return success;
    }

    private void diagnose(IOException ex, String message) {
        if ((timeoutExpired || isTimeout(ex)) && timeoutBudgetSeconds > 0) {
            out.println(message + ": timed out after " + timeoutBudgetSeconds + "s");
            return;
        }
        String exMessage = ex.getClass().getSimpleName() + " - " + ex.getLocalizedMessage();
        out.println(message + ": " + exMessage);
    }

    private static boolean isTimeout(IOException ex) {
        return ex instanceof InterruptedIOException
                || "Connection timed out.".equals(ex.getLocalizedMessage());
    }

}
