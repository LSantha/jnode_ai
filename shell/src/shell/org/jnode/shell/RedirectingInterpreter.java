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
 
package org.jnode.shell;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

import org.apache.log4j.Logger;
import org.jnode.shell.help.Help;
import org.jnode.shell.help.HelpException;
import org.jnode.shell.help.HelpFactory;
import org.jnode.shell.io.CommandIO;
import org.jnode.shell.io.CommandInput;
import org.jnode.shell.io.CommandOutput;
import org.jnode.shell.syntax.Argument;
import org.jnode.shell.syntax.FileArgument;

/**
 * This command interpreter supports simple input and output redirection and
 * pipelines.
 * 
 * @author crawley@jnode.org
 */
public class RedirectingInterpreter extends DefaultInterpreter implements
        ThreadExitListener {

    public static final Factory FACTORY = new Factory() {
        public CommandInterpreter create() {
            return new RedirectingInterpreter();
        }

        public String getName() {
            return "redirecting";
        }
    };

    private static final Logger LOG = Logger.getLogger(RedirectingInterpreter.class);

    @Override
    public String getName() {
        return "redirecting";
    }

    @Override
    protected int interpret(CommandShell shell, String line) throws ShellException {
        Tokenizer tokenizer = new Tokenizer(line, REDIRECTS_FLAG);
        List<SequenceDescriptor> sequence = new LinkedList<SequenceDescriptor>();
        parse(tokenizer, sequence, false);
        if (sequence.isEmpty()) {
            return 0; // empty command line.
        }
        if (sequence.size() == 1) {
            // Preserve the historical single-pipeline contract: ShellException
            // failures propagate to the caller.  Only multi-pipeline sequences
            // convert failures to rc == 1 for '&&' / '||' / ';' semantics.
            SequenceDescriptor seq = sequence.get(0);
            if (seq.background) {
                return runSequenceInBackground(shell, seq.pipeline);
            }
            return runSequence(shell, seq.pipeline);
        }
        int rc = 0;
        for (int i = 0; i < sequence.size(); i++) {
            SequenceDescriptor seq = sequence.get(i);
            if (i > 0) {
                String op = seq.operatorBefore;
                if (AND_IF.equals(op) && rc != 0) {
                    continue;
                } else if (OR_IF.equals(op) && rc == 0) {
                    continue;
                }
                // ';' always executes
            }
            try {
                if (seq.background) {
                    rc = runSequenceInBackground(shell, seq.pipeline);
                } else {
                    rc = runSequence(shell, seq.pipeline);
                }
            } catch (ShellControlException ex) {
                throw ex;
            } catch (ShellException ex) {
                // A per-pipeline failure (e.g. unknown command, bad redirection)
                // should not abort the whole '&&' / '||' / ';' sequence; record it
                // as a failure return code so that conditional execution works.
                shell.diagnose(ex, null);
                rc = 1;
            }
        }
        return rc;
    }

    private int runSequence(CommandShell shell, List<CommandDescriptor> commands)
        throws ShellException {
        int len = commands.size();
        if (len == 0) {
            return 0;
        } else if (len == 1) {
            return runCommand(shell, commands.get(0));
        } else {
            return runPipeline(shell, commands);
        }
    }

    @Override
    public Completable parsePartial(CommandShell shell, String line)
        throws ShellException {
        Tokenizer tokenizer = new Tokenizer(line, REDIRECTS_FLAG);
        List<SequenceDescriptor> sequence = new LinkedList<SequenceDescriptor>();
        return parse(tokenizer, sequence, true);
    }
    
    @Override
    public boolean help(CommandShell shell, String line, PrintWriter pw) throws ShellException {
        Tokenizer tokenizer = new Tokenizer(line, REDIRECTS_FLAG);
        List<SequenceDescriptor> sequence = new LinkedList<SequenceDescriptor>();
        parse(tokenizer, sequence, true);
        CommandLine cmd = getLastCommand(sequence);
        if (cmd == null) {
            return false;
        }
        // We'll show the help for the last command in the last pipeline.
        CommandInfo cmdInfo = cmd.getCommandInfo(shell);
        if (cmdInfo != null) {
            try {
                Help help = HelpFactory.getHelpFactory().getHelp(cmd.getCommandName(), cmdInfo);
                help.usage(pw);
                return true;
            } catch (HelpException ex) {
                LOG.info("Unexpected error while getting help for alias / class '" + 
                        cmd.getCommandName() + "': " + ex.getMessage(), ex);
            }
        }
        return false;
    }

    private CommandLine getLastCommand(List<SequenceDescriptor> sequence) {
        for (int i = sequence.size() - 1; i >= 0; i--) {
            List<CommandDescriptor> pipeline = sequence.get(i).pipeline;
            if (!pipeline.isEmpty()) {
                return pipeline.get(pipeline.size() - 1).commandLine;
            }
        }
        return null;
    }

    @Override
    public String escapeWord(String word) {
        return escapeWord(word, true);
    }

    /**
     * This method parses the shell input into command lines.  If we are completing,
     * then we return a Completable that will do completion for / after the last token
     * according to the parser's syntactic context.  (Normally the Completable is a 
     * CommandLine, but if we at / expecting a redirection filename, it will be a
     * Completer for the filename.)
     * <p>
     * The input is parsed as a sequence of pipelines separated by '&&', '||' and
     * ';' operators with POSIX shell compatible semantics; a trailing standalone
     * '&' marks the last pipeline as a background pipeline.  Each pipeline is a
     * sequence of commands separated by '|' with optional '&lt;' / '&gt;'
     * redirections on each command.  Unless we are completing, the argument
     * tokens of each command have their pathname patterns expanded (see
     * {@link DefaultInterpreter#expandPathPatterns}).
     * 
     * @param tokenizer the source of shell input tokens
     * @param sequence a list for accumulating the parsed pipelines and their
     *        preceding '&&' / '||' / ';' operators
     * @param completing if <code>true</code> we are completing.
     * @return a Completer or <code>null</code>
     * @throws ShellSyntaxException
     */
    private Completable parse(Tokenizer tokenizer,
            List<SequenceDescriptor> sequence, boolean completing)
        throws ShellSyntaxException {
        boolean wspAfter = tokenizer.whitespaceAfterLast();
        List<CommandDescriptor> currentPipeline = new ArrayList<CommandDescriptor>();
        String pendingOp = null;
        boolean trailingPipe = false;
        boolean trailingSequenceOp = false;
        List<CommandLine.Token> args = new ArrayList<CommandLine.Token>();
        while (tokenizer.hasNext()) {
            trailingPipe = false;
            trailingSequenceOp = false;
            CommandLine.Token commandToken = tokenizer.next();
            if (commandToken.tokenType == SPECIAL) {
                throw new ShellSyntaxException("Misplaced '" +
                        commandToken.text + "': expected a command name");
            }
            
            List<Redirection> redirects = new ArrayList<Redirection>();
            boolean pipeTo = false;
            String pipelineTerminator = null;
            args.clear();
            while (tokenizer.hasNext()) {
                CommandLine.Token token = tokenizer.next();
                if (token.tokenType == SPECIAL) {
                    if (isRedirectToken(token.text)) {
                        Completable completer = parseRedirect(tokenizer, redirects,
                                token, completing, wspAfter);
                        if (completer != null) {
                            return completer;
                        }
                        continue;
                    } else if (token.text.equals("|")) {
                        pipeTo = true;
                        break;
                    } else if (AND_IF.equals(token.text) || OR_IF.equals(token.text) ||
                            SEMI.equals(token.text)) {
                        pipelineTerminator = token.text;
                        break;
                    } else if (AMP.equals(token.text)) {
                        if (hasRemainingToken(tokenizer)) {
                            throw new ShellSyntaxException(
                                    "unsupported '&' in middle of a command: " +
                                    "'&' is only supported at the end of a command line");
                        }
                        pipelineTerminator = token.text;
                        break;
                    } else {
                        throw new ShellSyntaxException(
                                "unrecognized symbol: '" + token.text + "'");
                    }
                } else {
                    args.add(token);
                }
            }
            CommandLine.Token[] argVec =
                    args.toArray(new CommandLine.Token[args.size()]);

            CommandLine cl = new CommandLine(commandToken,
                    completing ? argVec : expandPathPatterns(argVec), null);
            currentPipeline.add(new CommandDescriptor(cl, redirects, pipeTo));
            if (pipelineTerminator != null) {
                boolean background = AMP.equals(pipelineTerminator);
                sequence.add(new SequenceDescriptor(currentPipeline, pendingOp, background));
                if (background) {
                    currentPipeline = new ArrayList<CommandDescriptor>();
                    trailingSequenceOp = true;
                    break;
                }
                pendingOp = pipelineTerminator;
                currentPipeline = new ArrayList<CommandDescriptor>();
                if (!tokenizer.hasNext()) {
                    if (!completing) {
                        throw new ShellSyntaxException(
                                "no command after '" + pipelineTerminator + "'");
                    }
                    trailingSequenceOp = true;
                    break;
                }
                // else continue with the next pipeline
            } else if (pipeTo) {
                if (!tokenizer.hasNext()) {
                    if (!completing) {
                        throw new ShellSyntaxException("no command after '|'");
                    }
                    trailingPipe = true;
                    break;
                }
                // else continue with the next command in the same pipeline
            } else {
                // End of tokens: the current pipeline is complete.
                if (!tokenizer.hasNext()) {
                    break;
                }
            }
        }
        if (!currentPipeline.isEmpty()) {
            sequence.add(new SequenceDescriptor(currentPipeline, pendingOp));
        }
        if (completing) {
            if (trailingPipe || trailingSequenceOp || sequence.isEmpty()) {
                return new CommandLine("", null);
            } else {
                CommandLine res = getLastCommand(sequence);
                res.setArgumentAnticipated(wspAfter);
                return res;
            }
        } else {
            return null;
        }
    }

    private CommandLine.Token parseFileName(Tokenizer tokenizer, String special)
        throws ShellSyntaxException {
        if (!tokenizer.hasNext()) {
            return null;
        }
        CommandLine.Token token = tokenizer.next();
        if (token.tokenType == SPECIAL) {
            throw new ShellSyntaxException("misplaced '" + token + "'");
        }
        if (token.text.isEmpty()) {
            throw new ShellSyntaxException("empty '" + special + "' file name");
        }
        return token;
    }

    private static boolean isRedirectToken(String text) {
        int i = 0;
        while (i < text.length() && text.charAt(i) >= '0' && text.charAt(i) <= '9') {
            i++;
        }
        return i < text.length()
                && (text.charAt(i) == '<' || text.charAt(i) == '>');
    }

    private static int parseFd(String digits, String text) throws ShellSyntaxException {
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException ex) {
            throw new ShellSyntaxException("unsupported file descriptor in redirection '"
                    + text + "'");
        }
    }

    private Completable parseRedirect(Tokenizer tokenizer, List<Redirection> redirects,
            CommandLine.Token token, boolean completing, boolean wspAfter)
        throws ShellSyntaxException {
        String text = token.text;
        int idx = 0;
        while (idx < text.length() && text.charAt(idx) >= '0' && text.charAt(idx) <= '9') {
            idx++;
        }
        int fd = idx > 0 ? parseFd(text.substring(0, idx), text) : -1;
        boolean input = text.charAt(idx) == '<';
        idx++;
        if (!input && idx < text.length() && text.charAt(idx) == '>') {
            String replacement = (fd >= 0 ? String.valueOf(fd) : "") + ">";
            throw new ShellSyntaxException("unsupported '" + text
                    + "' redirection: use '" + replacement + "' instead");
        }
        boolean duplicate = false;
        boolean close = false;
        int targetFd = -1;
        if (idx < text.length() && text.charAt(idx) == '&') {
            duplicate = true;
            idx++;
            if (idx < text.length() && text.charAt(idx) == '-') {
                close = true;
            } else {
                int start = idx;
                while (idx < text.length() && text.charAt(idx) >= '0'
                        && text.charAt(idx) <= '9') {
                    idx++;
                }
                targetFd = parseFd(text.substring(start, idx), text);
            }
        }
        if (fd < 0) {
            fd = input ? Command.STD_IN : Command.STD_OUT;
        }
        if (fd < Command.STD_IN || fd > Command.STD_ERR) {
            throw new ShellSyntaxException("unsupported file descriptor '" + fd
                    + "' in redirection '" + text + "'");
        }
        if (input && fd != Command.STD_IN) {
            throw new ShellSyntaxException("invalid redirection '" + text
                    + "': file descriptor " + fd + " is not an input descriptor");
        }
        if (!input && fd == Command.STD_IN) {
            throw new ShellSyntaxException("invalid redirection '" + text
                    + "': file descriptor " + fd + " is not an output descriptor");
        }
        if (duplicate && !close) {
            if (targetFd < Command.STD_IN || targetFd > Command.STD_ERR) {
                throw new ShellSyntaxException("unsupported file descriptor '" + targetFd
                        + "' in redirection '" + text + "'");
            }
            if (input && targetFd != Command.STD_IN) {
                throw new ShellSyntaxException("invalid redirection '" + text
                        + "': file descriptor " + targetFd + " is not an input descriptor");
            }
            if (!input && targetFd == Command.STD_IN) {
                throw new ShellSyntaxException("invalid redirection '" + text
                        + "': file descriptor " + targetFd + " is not an output descriptor");
            }
        }
        if (duplicate) {
            redirects.add(new Redirection(fd, input, true, close, targetFd, null));
            return null;
        }
        CommandLine.Token fileName = parseFileName(tokenizer, text);
        if (fileName == null && !completing) {
            throw new ShellSyntaxException("no filename after '" + text + "'");
        } else if (completing
                && (fileName == null || (!tokenizer.hasNext() && !wspAfter))) {
            return new ArgumentCompleter(
                    new FileArgument("?", Argument.MANDATORY, null), fileName);
        }
        redirects.add(new Redirection(fd, input, false, false, -1, fileName));
        return null;
    }

    private static CommandIO streamForFd(int fd, CommandIO in, CommandIO out,
            CommandIO err) {
        if (fd == Command.STD_IN) {
            return in;
        } else if (fd == Command.STD_OUT) {
            return out;
        }
        return err;
    }

    private static void addOpenedStream(List<CommandIO> opened, CommandIO stream) {
        if (opened != null && !opened.contains(stream)) {
            opened.add(stream);
        }
    }

    private CommandIO[] applyRedirections(CommandDescriptor desc,
            List<CommandIO> openedStreams) throws ShellException {
        return applyRedirections(desc, openedStreams, CommandLine.DEFAULT_STDIN,
                CommandLine.DEFAULT_STDOUT, CommandLine.DEFAULT_STDERR);
    }

    private CommandIO[] applyRedirections(CommandDescriptor desc,
            List<CommandIO> openedStreams, CommandIO initialIn,
            CommandIO initialOut, CommandIO initialErr) throws ShellException {
        CommandIO in = initialIn;
        CommandIO out = initialOut;
        CommandIO err = initialErr;
        for (Redirection redirection : desc.redirections) {
            if (redirection.duplicate) {
                CommandIO target = redirection.close ? CommandLine.DEVNULL
                        : streamForFd(redirection.targetFd, in, out, err);
                if (redirection.fd == Command.STD_IN) {
                    in = target;
                } else if (redirection.fd == Command.STD_OUT) {
                    out = target;
                } else {
                    err = target;
                }
            } else if (redirection.input) {
                try {
                    in = new CommandInput(new FileInputStream(redirection.fileName.text));
                } catch (IOException ex) {
                    throw new ShellInvocationException("cannot open '"
                            + redirection.fileName.text + "': " + ex.getMessage(), ex);
                }
                addOpenedStream(openedStreams, in);
            } else {
                CommandIO stream;
                try {
                    stream = new CommandOutput(
                            new FileOutputStream(redirection.fileName.text));
                } catch (IOException ex) {
                    throw new ShellInvocationException("cannot open '"
                            + redirection.fileName.text + "': " + ex.getMessage(), ex);
                }
                addOpenedStream(openedStreams, stream);
                if (redirection.fd == Command.STD_OUT) {
                    out = stream;
                } else {
                    err = stream;
                }
            }
        }
        return new CommandIO[] {in, out, err, CommandLine.DEFAULT_STDERR};
    }

    private static void closeOpenedStreams(List<CommandIO> streams) {
        if (streams == null) {
            return;
        }
        for (CommandIO stream : streams) {
            try {
                stream.close();
            } catch (IOException ex) {
                // squash
            }
        }
    }

    private static void closePipelineStreams(List<CommandDescriptor> descs) {
        for (CommandDescriptor desc : descs) {
            closeOpenedStreams(desc.openedStreams);
        }
    }

    private int runCommand(CommandShell shell, CommandDescriptor desc)
        throws ShellException {
        List<CommandIO> openedStreams = new ArrayList<CommandIO>();
        try {
            desc.commandLine.setStreams(applyRedirections(desc, openedStreams));
            return shell.invoke(desc.commandLine, null, null);
        } finally {
            for (CommandIO stream : openedStreams) {
                try {
                    stream.close();
                } catch (IOException ex) {
                    // squash
                }
            }
        }
    }

    private int runCommandInBackground(final CommandShell shell, final CommandDescriptor desc)
        throws ShellException {
        final List<CommandIO> opened = new ArrayList<CommandIO>(2);
        CommandIO[] ios;
        try {
            ios = applyRedirections(desc, opened);
        } catch (ShellException ex) {
            closeOpenedStreams(opened);
            throw ex;
        } catch (RuntimeException ex) {
            closeOpenedStreams(opened);
            throw ex;
        }
        desc.openedStreams = opened;
        desc.commandLine.setStreams(ios);
        final Job job = shell.getJobTable().addJob(desc.commandLine.toString());
        CommandThread thread;
        try {
            thread = shell.invokeAsynchronous(desc.commandLine);
        } catch (UnsupportedOperationException ex) {
            return runCommandOnPlainThread(shell, desc, opened, job);
        } catch (ShellFailureException ex) {
            return runCommandOnPlainThread(shell, desc, opened, job);
        } catch (ShellException ex) {
            shell.getJobTable().removeJob(job);
            closeOpenedStreams(opened);
            desc.openedStreams = null;
            throw ex;
        } catch (RuntimeException ex) {
            shell.getJobTable().removeJob(job);
            closeOpenedStreams(opened);
            desc.openedStreams = null;
            throw ex;
        }
        desc.thread = thread;
        List<CommandDescriptor> bgDescs = new ArrayList<CommandDescriptor>(1);
        bgDescs.add(desc);
        try {
            thread.start(backgroundExitListener(bgDescs, job));
        } catch (ShellException ex) {
            shell.getJobTable().removeJob(job);
            closeOpenedStreams(opened);
            throw ex;
        } catch (RuntimeException ex) {
            shell.getJobTable().removeJob(job);
            closeOpenedStreams(opened);
            throw ex;
        }
        return 0;
    }

    private int runCommandOnPlainThread(final CommandShell shell, final CommandDescriptor desc,
            final List<CommandIO> opened, final Job job) {
        try {
            Thread thread = new Thread(new Runnable() {
                public void run() {
                    int rc = 0;
                    Throwable failure = null;
                    try {
                        rc = shell.invoke(desc.commandLine, null, null);
                    } catch (Throwable ex) {
                        failure = ex;
                        rc = 1;
                        shell.diagnose(ex, desc.commandLine);
                    } finally {
                        closeOpenedStreams(opened);
                        desc.openedStreams = null;
                        job.complete(rc, failure);
                    }
                }
            }, "background:" + desc.commandLine.getCommandName());
            thread.start();
        } catch (RuntimeException ex) {
            shell.getJobTable().removeJob(job);
            closeOpenedStreams(opened);
            desc.openedStreams = null;
            throw ex;
        }
        return 0;
    }

    private int runSequenceInBackground(CommandShell shell, List<CommandDescriptor> commands)
        throws ShellException {
        int len = commands.size();
        if (len == 0) {
            return 0;
        } else if (len == 1) {
            return runCommandInBackground(shell, commands.get(0));
        }
        try {
            createPipelineThreads(shell, commands);
        } catch (ShellException ex) {
            closePipelineStreams(commands);
            throw ex;
        } catch (RuntimeException ex) {
            closePipelineStreams(commands);
            throw ex;
        }
        final Job job = shell.getJobTable().addJob(formatCommandLine(commands));
        ThreadExitListener listener = backgroundExitListener(commands, job);
        try {
            for (CommandDescriptor desc : commands) {
                desc.thread.start(listener);
            }
        } catch (ShellException ex) {
            shell.getJobTable().removeJob(job);
            closePipelineStreams(commands);
            throw ex;
        } catch (RuntimeException ex) {
            shell.getJobTable().removeJob(job);
            closePipelineStreams(commands);
            throw ex;
        }
        return 0;
    }

    private static String formatCommandLine(List<CommandDescriptor> descs) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < descs.size(); i++) {
            if (i > 0) {
                sb.append(" | ");
            }
            sb.append(descs.get(i).commandLine.toString());
        }
        return sb.toString();
    }

    private ThreadExitListener backgroundExitListener(final List<CommandDescriptor> descs,
            final Job job) {
        final int[] remaining = new int[] {descs.size()};
        final int lastIndex = descs.size() - 1;
        return new ThreadExitListener() {
            public void notifyThreadExited(CommandThread thread) {
                boolean matched = false;
                for (CommandDescriptor desc : descs) {
                    if (thread == desc.thread) {
                        closeOpenedStreams(desc.openedStreams);
                        desc.openedStreams = null;
                        matched = true;
                        break;
                    }
                }
                if (!matched || job == null) {
                    return;
                }
                synchronized (remaining) {
                    remaining[0]--;
                    if (remaining[0] > 0) {
                        return;
                    }
                }
                int rc = descs.get(lastIndex).thread.getReturnCode();
                Throwable failure = descs.get(lastIndex).thread.getTerminatingException();
                for (CommandDescriptor desc : descs) {
                    Throwable ex = desc.thread.getTerminatingException();
                    if (failure == null && ex != null) {
                        failure = ex;
                    }
                    int stageRc = desc.thread.getReturnCode();
                    if (rc == 0 && stageRc != 0) {
                        rc = stageRc;
                    }
                }
                job.complete(rc, failure);
            }
        };
    }

    private void createPipelineThreads(CommandShell shell,
            List<CommandDescriptor> descs) throws ShellException {
        int nosStages = descs.size();
        CommandIO[][] stageStreams = new CommandIO[nosStages][];
        int stageNo = 0;
        PipedOutputStream prevPipeOut = null;
        CommandIO prevPipeStream = null;
        for (CommandDescriptor desc : descs) {
            desc.openedStreams = new ArrayList<CommandIO>(2);
            CommandIO pipeInStream = null;
            CommandIO initialIn;
            if (stageNo > 0) {
                if (prevPipeOut != null) {
                    PipedInputStream pipeIn = new PipedInputStream();
                    try {
                        pipeIn.connect(prevPipeOut);
                    } catch (IOException ex) {
                        throw new ShellInvocationException(
                                "Problem connecting pipe", ex);
                    }
                    pipeInStream = new CommandInput(pipeIn);
                    desc.openedStreams.add(pipeInStream);
                    initialIn = pipeInStream;
                } else {
                    initialIn = CommandLine.DEVNULL;
                }
            } else {
                initialIn = CommandLine.DEFAULT_STDIN;
            }
            PipedOutputStream stagePipeOut = null;
            CommandIO pipeStream = null;
            CommandIO initialOut;
            if (stageNo < nosStages - 1) {
                stagePipeOut = new PipedOutputStream();
                pipeStream = new CommandOutput(new PrintStream(stagePipeOut));
                desc.openedStreams.add(pipeStream);
                initialOut = pipeStream;
            } else {
                initialOut = CommandLine.DEFAULT_STDOUT;
            }
            CommandIO[] initialStreams = applyRedirections(desc, desc.openedStreams,
                    initialIn, initialOut, CommandLine.DEFAULT_STDERR);
            CommandIO in = initialStreams[Command.STD_IN];
            CommandIO out = initialStreams[Command.STD_OUT];
            CommandIO err = initialStreams[Command.STD_ERR];
            if (stageNo > 0 && prevPipeOut != null && in != pipeInStream) {
                CommandIO[] prevIOs = stageStreams[stageNo - 1];
                for (int i = 0; i < prevIOs.length; i++) {
                    if (prevIOs[i] == prevPipeStream) {
                        prevIOs[i] = CommandLine.DEVNULL;
                    }
                }
                try {
                    prevPipeOut.close();
                } catch (IOException ex) {
                    // squash
                }
            }
            stageStreams[stageNo] = initialStreams;
            prevPipeOut = null;
            prevPipeStream = null;
            if (stageNo < nosStages - 1) {
                if (out == pipeStream || err == pipeStream) {
                    prevPipeOut = stagePipeOut;
                    prevPipeStream = pipeStream;
                } else {
                    try {
                        stagePipeOut.close();
                    } catch (IOException ex) {
                        // squash
                    }
                    desc.openedStreams.remove(pipeStream);
                }
            }
            stageNo++;
        }
        for (int i = 0; i < nosStages; i++) {
            CommandDescriptor desc = descs.get(i);
            desc.commandLine.setStreams(stageStreams[i]);
            try {
                desc.thread = shell.invokeAsynchronous(desc.commandLine);
            } catch (UnsupportedOperationException ex) {
                throw new ShellInvocationException(
                        "The current invoker does not support pipelines", ex);
            }
        }
    }

    private synchronized int runPipeline(CommandShell shell,
            List<CommandDescriptor> descs) throws ShellException {
        int nosStages = descs.size();
        try {
            createPipelineThreads(shell, descs);

            currentDescriptors = descs;
            threadsLeft = descs.size();

            // Start all threads.
            for (CommandDescriptor desc : descs) {
                desc.thread.start(this);
            }

            // Wait until they have finished
            while (threadsLeft > 0) {
                try {
                    wait();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    return -1;
                }
            }
            return descs.get(nosStages - 1).thread.getReturnCode();
        } finally {
            // Close any remaining streams.
            closePipelineStreams(descs);
            // TODO deal with any left over threads
        }
    }

    private List<CommandDescriptor> currentDescriptors;
    private int threadsLeft;

    /**
     * Callback to deal with a thread that has exited.
     * 
     * @param thread
     */
    public synchronized void notifyThreadExited(CommandThread thread) {
        // If the thread owned any input or output streams, they need to
        // be closed. In particular, this will cause the next downstream
        // command in a pipeline to see an "end of file".
        for (CommandDescriptor desc : currentDescriptors) {
            if (thread == desc.thread) {
                if (desc.openedStreams == null) {
                    throw new ShellFailureException("bad thread exit callback");
                }
                for (CommandIO stream : desc.openedStreams) {
                    try {
                        stream.close();
                    } catch (IOException ex) {
                        // squash
                    }
                }
                desc.openedStreams = null;
                threadsLeft--;
                notify();
                break;
            }
        }
    }

    private static class Redirection {
        public final int fd;
        public final boolean input;
        public final boolean duplicate;
        public final boolean close;
        public final int targetFd;
        public final CommandLine.Token fileName;

        public Redirection(int fd, boolean input, boolean duplicate, boolean close,
                int targetFd, CommandLine.Token fileName) {
            super();
            this.fd = fd;
            this.input = input;
            this.duplicate = duplicate;
            this.close = close;
            this.targetFd = targetFd;
            this.fileName = fileName;
        }
    }

    private static class CommandDescriptor {
        public final CommandLine commandLine;
        public final List<Redirection> redirections;
        public final boolean pipeTo;
        public List<CommandIO> openedStreams;
        public CommandThread thread;

        public CommandDescriptor(CommandLine commandLine,
                List<Redirection> redirections, boolean pipeTo) {
            super();
            this.commandLine = commandLine;
            this.redirections = new ArrayList<Redirection>(redirections);
            this.pipeTo = pipeTo;
        }
    }

    /**
     * A single pipeline in a '&&' / '||' / ';' sequence, together with the
     * operator that precedes it ({@code null} for the first pipeline).
     */
    private static class SequenceDescriptor {
        public final List<CommandDescriptor> pipeline;
        public final String operatorBefore;
        public final boolean background;

        public SequenceDescriptor(List<CommandDescriptor> pipeline, String operatorBefore) {
            this(pipeline, operatorBefore, false);
        }

        public SequenceDescriptor(List<CommandDescriptor> pipeline, String operatorBefore,
                boolean background) {
            this.pipeline = pipeline;
            this.operatorBefore = operatorBefore;
            this.background = background;
        }
    }
}
