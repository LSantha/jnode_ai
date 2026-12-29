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

package org.jnode.command.net;

import java.io.PrintWriter;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.Map;
import java.util.Timer;
import java.util.concurrent.ConcurrentHashMap;
import java.util.TimerTask;

import org.jnode.net.SocketBuffer;
import org.jnode.net.ethernet.EthernetConstants;
import org.jnode.net.ipv4.IPv4Address;
import org.jnode.net.ipv4.IPv4Constants;
import org.jnode.net.ipv4.IPv4Header;
import org.jnode.net.ipv4.icmp.ICMPEchoHeader;
import org.jnode.net.ipv4.icmp.ICMPListener;
import org.jnode.net.ipv4.icmp.ICMPProtocol;
import org.jnode.net.ipv4.layer.IPv4NetworkLayer;
import org.jnode.net.util.NetUtils;
import org.jnode.shell.AbstractCommand;
import org.jnode.shell.syntax.Argument;
import org.jnode.shell.syntax.HostNameArgument;

/**
 * @author JPG
 */
public class PingCommand extends AbstractCommand implements ICMPListener {

    private static final String help_host = "the target host";
    private static final String help_super = "Ping the specified host";
    private static final String fmt_unknown_host = "Unknown host: %s\n";
    private static final String fmt_ping = "Ping %s attempt %d%n";
    private static final String fmt_reply = "Reply from %s: %d bytes of data ttl=%d seq=%d time=%dms%n";
    private static final String fmt_stats = "-> Packet statistics%n%s%n";
    private static final String fmt_get_stats = "%d packets transmitted, %d packets received%nround-trip min/avg/max" +
                                                " = %d/%.3f/%dms";

    // FIXME Some of the following could be command parameters ...
    final Statistics stat = new Statistics();
    private boolean wait = true;
    private int count = 4;
    private boolean dontFragment = false;
    private IPv4Address dst;
    private boolean flood = false;
    private int interval = 6000;
    private int size = 64;
    private long timeout = 5000;
    private int ttl = 255;

    private final HostNameArgument argHost;

    public PingCommand() {
        super(help_super);
        argHost = new HostNameArgument("host", Argument.MANDATORY, help_host);
        registerArguments(argHost);
    }

    public static void main(String[] args) throws Exception {
        new PingCommand().execute(args);
    }

    public void execute() throws SocketException, InterruptedException {
        try {
            this.dst = new IPv4Address(argHost.getAsInetAddress());
        } catch (UnknownHostException ex) {
            getError().getPrintWriter().format(fmt_unknown_host, ex.getLocalizedMessage());
            exit(1);
        }
        final PrintWriter out = getOutput().getPrintWriter();

        final IPv4Header netHeader =
                new IPv4Header(0, this.ttl, IPv4Constants.IPPROTO_ICMP, this.dst, 8);
        netHeader.setDontFragment(this.dontFragment);

        final IPv4NetworkLayer netLayer =
                (IPv4NetworkLayer) NetUtils.getNLM().getNetworkLayer(EthernetConstants.ETH_P_IP);
        final ICMPProtocol icmpProtocol =
                (ICMPProtocol) netLayer.getProtocol(ICMPProtocol.IPPROTO_ICMP);
        icmpProtocol.addListener(this);
        try {
            int id_count = 0;
            int seq_count = 1;
            while (this.count != 0) {
                out.format(fmt_ping, dst, seq_count);

                if (!this.flood) {
                    this.wait = true;
                }

                SocketBuffer packet = new SocketBuffer();
                packet.insert(this.size);
                ICMPEchoHeader transportHeader = new ICMPEchoHeader(id_count, seq_count);
                transportHeader.prefixTo(packet);

                Request r =
                        new Request(this.stat, this.timeout, System.currentTimeMillis(), id_count,
                                seq_count);
                registerRequest(r);

                netLayer.transmit(netHeader, packet);
                r.arm();

                while (this.wait) {
                    Thread.sleep(Math.min(500, this.interval));
                    synchronized (this) {
                        if (response) {
                            out.format(fmt_reply,
                                dst.toString(), hdr1.getDataLength(), hdr1.getTtl(), hdr2.getSeqNumber(), roundt);
                            response = false;
                        }
                    }
                }
                this.count--;
                seq_count++;
            }

            long cleanupDeadline = System.currentTimeMillis() + 100;
            while (!isEmpty() && (System.currentTimeMillis() < cleanupDeadline)) {
                Thread.sleep(10);
            }
        } finally {
            icmpProtocol.removeListener(this);
        }

        out.format(fmt_stats, this.stat.getStatistics());
    }

    public void packetReceived(SocketBuffer skbuf) {
        long received = System.currentTimeMillis();

        IPv4Header hdr1 = (IPv4Header) skbuf.getNetworkLayerHeader();
        ICMPEchoHeader hdr2 = (ICMPEchoHeader) skbuf.getTransportLayerHeader();

        final int seq = hdr2.getSeqNumber();
        Request r = lookupRequest(seq);
        if (r == null || !r.matches(hdr2.getIdentifier()) || !r.claimReply()) {
            // unknown request, another request's reply (mismatched
            // identifier), or already finished: claimReply() and
            // timeoutFired() decide exactly once what happens to a request
            return;
        }
        removeRequest(seq);

        gotResponse(hdr1, hdr2, received - r.getTimestamp());
    }

    private synchronized void gotResponse(IPv4Header hdr1, ICMPEchoHeader hdr2, long roundtrip) {
        this.hdr1 = hdr1;
        this.hdr2 = hdr2;
        this.roundt = roundtrip;
        response = true;
        wait = false;
        this.stat.recordPacket(roundtrip);
    }

    // response data
    private boolean response;
    private long roundt;
    private IPv4Header hdr1;
    private ICMPEchoHeader hdr2;

    // requests are tracked here; touched by the command thread, the ICMP
    // listener thread and the timer threads, hence the concurrent map
    private final Map<Integer, Request> requests = new ConcurrentHashMap<Integer, Request>();

    void registerRequest(Request r) {
        requests.put(r.seq, r);
    }

    private Request removeRequest(int seq) {
        return requests.remove(seq);
    }

    Request lookupRequest(int seq) {
        return requests.get(seq);
    }

    private boolean isEmpty() {
        return requests.isEmpty();
    }

    class Request extends TimerTask {
        private final Timer timer = new Timer();
        /**
         * Set exactly once, by either claimReply() or timeoutFired():
         * whichever wins decides whether the request counts as received
         * or as lost.
         */
        private boolean finished = false;
        private final Statistics stat;
        private final long timestamp;
        private final long timeout;
        private final int id, seq;

        Request(Statistics stat, long timeout, long timestamp, int id, int seq) {
            this.stat = stat;
            this.timeout = timeout;
            this.timestamp = timestamp;
            this.id = id;
            this.seq = seq;
        }

        synchronized void arm() {
            if (!finished) {
                timer.schedule(this, timeout);
            }
        }

        public void run() {
            timeoutFired();
        }

        /**
         * The reply did not arrive in time: mark the request lost. No-ops
         * when a reply claimed the request first, so a request is never
         * counted both lost and received.
         */
        synchronized void timeoutFired() {
            if (finished) {
                return;
            }
            finished = true;
            timer.cancel();
            stat.recordLost();
            removeRequest(this.seq);
            wait = false;
        }

        /**
         * True iff the reply's identifier matches this request.
         */
        boolean matches(int id) {
            return this.id == id;
        }

        /**
         * Atomically claim the reply for this request. Returns false when
         * the request is unknown to us or already finished (a duplicate
         * reply, or a timeout that fired first).
         */
        synchronized boolean claimReply() {
            if (finished) {
                return false;
            }
            finished = true;
            timer.cancel();
            return true;
        }

        synchronized boolean isFinished() {
            return finished;
        }

        long getTimestamp() {
            return timestamp;
        }

        int getId() {
            return id;
        }

        int getSeq() {
            return seq;
        }
    }

    class Statistics {
        private int received = 0, lost = 0;
        private long min = Integer.MAX_VALUE, max = 0;
        private long sum;

        void recordPacket(long roundtrip) {
            received++;
            if (roundtrip < min) {
                min = roundtrip;
            }
            if (roundtrip > max) {
                max = roundtrip;
            }
            sum += roundtrip;
        }

        void recordLost() {
            lost++;
        }

        int getReceived() {
            return received;
        }

        int getLost() {
            return lost;
        }

        String getStatistics() {
            int packets = received + lost;
            if (received == 0) {
                return String.format("%d packets transmitted, 0 packets received%n" +
                        "round-trip min/avg/max = unavailable", packets);
            }
            float avg = sum / (float) received;
            return String.format(fmt_get_stats, packets, received, min, avg, max);
        }
    }
}
