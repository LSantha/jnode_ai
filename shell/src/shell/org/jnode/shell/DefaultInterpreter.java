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

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.Reader;
import java.io.StringReader;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedList;
import java.util.List;
import java.util.NoSuchElementException;

import org.apache.log4j.Logger;
import org.jnode.shell.CommandLine.Token;
import org.jnode.shell.help.Help;
import org.jnode.shell.help.HelpException;
import org.jnode.shell.help.HelpFactory;

/**
 * This interpreter simply parses the command line into a command name and
 * arguments, with simple quoting and escaping.  This class also provides
 * infrastructure that is reused in the RedirectingInterpreter class.
 * 
 * @author crawley@jnode.org
 */
public class DefaultInterpreter implements CommandInterpreter {

    public static final Factory FACTORY = new Factory() {
        public CommandInterpreter create() {
            return new DefaultInterpreter();
        }

        public String getName() {
            return "default";
        }
    };

    static final String[] NO_ARGS = new String[0];
    
    private static final Logger LOG = Logger.getLogger(DefaultInterpreter.class);

    public static final int REDIRECTS_FLAG = 0x01;

    // Token types.
    public static final int LITERAL = 0;
    public static final int STRING = 1;
    public static final int CLOSED = 2;
    public static final int SPECIAL = 4;

    // Recognized meta-characters
    public static final char ESCAPE_CHAR = '\\';
    public static final char FULL_ESCAPE_CHAR = '\'';
    public static final char QUOTE_CHAR = '"';
    public static final char SPACE_CHAR = ' ';
    public static final char SEND_OUTPUT_TO_CHAR = '>';
    public static final char GET_INPUT_FROM_CHAR = '<';
    public static final char PIPE_CHAR = '|';
    public static final char AMP_CHAR = '&';
    public static final char SEMI_CHAR = ';';
    public static final char COMMENT_CHAR = '#';

    // Recognized multi-character / sequencing operators
    public static final String AND_IF = "&&";
    public static final String OR_IF = "||";
    public static final String SEMI = ";";
    public static final String AMP = "&";

    // Recognized '\' escapes
    private static final char ESCAPE_B = '\b';
    private static final char B = 'b';
    private static final char ESCAPE_N = '\n';
    private static final char N = 'n';
    private static final char ESCAPE_R = '\r';
    private static final char R = 'r';
    private static final char ESCAPE_T = '\t';
    private static final char T = 't';

    @Override
    public String getName() {
        return "default";
    }
    
    /**
     * {@inheritDoc}
     * 
     * The default interpreter treats a command script as a sequence of commands. 
     * Commands are expected to consist of exactly one line.  Any line whose first non-whitespace 
     * character is '#' will be ignored.  Command line arguments from the script are not supported,
     * and will result in a {@link ShellException} being thrown.
     */
    @Override
    public int interpret(CommandShell shell, Reader reader, boolean script, String alias, String[] args) 
        throws ShellException {
        if (args != null && args.length > 0) {
            throw new ShellInvocationException(
                    "The " + getName() + " interpreter does not support script file arguments");
        }
        try {
            BufferedReader br = new BufferedReader(reader);
            String line;
            int rc = 0;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.length() > 0 && !line.startsWith("#")) {
                    rc = interpret(shell, line);
                }
                if (!script) {
                    break;
                }
            }
            return rc;
        } catch (IOException ex) {
            throw new ShellInvocationException("Problem reading command: " + ex.getMessage(), ex);
        } finally {
            try {
                reader.close();
            } catch (IOException ex) {
                // ignore
            }
        }
    }
    
    @Override
    public Completable parsePartial(CommandShell shell, String line) throws ShellException {
        Tokenizer tokenizer = new Tokenizer(line);
        List<SequenceEntry> sequence = parseSequence(tokenizer, true);
        if (sequence.isEmpty()) {
            return new CommandLine("", null);
        }
        // A trailing '&&' / '||' / ';' / '&' means the next command is empty:
        // complete in an empty context, mirroring RedirectingInterpreter's
        // trailingSequenceOp handling.  (Help still uses the last command
        // via doParseCommandLine.)
        tokenizer.seek(0);
        CommandLine.Token last = null;
        while (tokenizer.hasNext()) {
            CommandLine.Token t = tokenizer.next();
            // Skip the empty token that a trailing '#...' comment produces.
            if (!isCommentToken(t)) {
                last = t;
            }
        }
        if (last != null && last.tokenType == SPECIAL &&
                (AND_IF.equals(last.text) || OR_IF.equals(last.text) || SEMI.equals(last.text) ||
                 AMP.equals(last.text))) {
            return new CommandLine("", null);
        }
        CommandLine res = sequence.get(sequence.size() - 1).commandLine;
        return res == null ? new CommandLine("", null) : res;
    }
    
    @Override
    public boolean help(CommandShell shell, String line, PrintWriter pw) throws ShellException {
        CommandLine cmd = doParseCommandLine(line);
        if (cmd == null) {
            return false;
        }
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
    
    protected int interpret(CommandShell shell, String line) 
        throws ShellException {
        Tokenizer tokenizer = new Tokenizer(line);
        List<SequenceEntry> sequence = parseSequence(tokenizer, false);
        if (sequence.isEmpty()) {
            return 0;
        }
        if (sequence.size() == 1) {
            // Preserve the historical single-command contract: per-command
            // ShellException failures propagate to the caller (e.g. unknown
            // command, TimeCommand, script-abort and test-harness exception
            // expectations).  Only multi-command sequences convert failures
            // to rc == 1 for '&&' / '||' / ';' semantics.
            SequenceEntry entry = sequence.get(0);
            if (entry.background) {
                return runBackground(shell, entry.commandLine);
            }
            return invokeCommand(shell, entry.commandLine);
        }
        int rc = 0;
        for (int i = 0; i < sequence.size(); i++) {
            SequenceEntry entry = sequence.get(i);
            if (i > 0) {
                String op = entry.operatorBefore;
                if (AND_IF.equals(op) && rc != 0) {
                    continue;
                } else if (OR_IF.equals(op) && rc == 0) {
                    continue;
                }
                // ';' always executes
            }
            try {
                if (entry.background) {
                    rc = runBackground(shell, entry.commandLine);
                } else {
                    rc = invokeCommand(shell, entry.commandLine);
                }
            } catch (ShellControlException ex) {
                throw ex;
            } catch (ShellException ex) {
                // A per-command failure (e.g. unknown command) should not abort
                // the whole sequence; record it as a failure return code.
                shell.diagnose(ex, null);
                rc = 1;
            }
        }
        return rc;
    }

    protected int invokeCommand(CommandShell shell, CommandLine commandLine)
        throws ShellException {
        if (DefaultShellBuiltins.isBuiltin(commandLine.getCommandName())) {
            return DefaultShellBuiltins.execute(shell, this, commandLine);
        }
        return shell.invoke(commandLine, null, shell.getShellState().getEnvironment());
    }

    protected int runBackground(CommandShell shell, final CommandLine commandLine)
        throws ShellException {
        final Job job = shell.getJobTable().addJob(commandLine.toString());
        CommandThread thread;
        try {
            thread = shell.invokeAsynchronous(commandLine);
        } catch (UnsupportedOperationException ex) {
            return runBackgroundOnPlainThread(shell, commandLine, job);
        } catch (ShellFailureException ex) {
            return runBackgroundOnPlainThread(shell, commandLine, job);
        } catch (ShellException ex) {
            shell.getJobTable().removeJob(job);
            throw ex;
        } catch (RuntimeException ex) {
            shell.getJobTable().removeJob(job);
            throw ex;
        }
        try {
            thread.start(new ThreadExitListener() {
                public void notifyThreadExited(CommandThread thread) {
                    job.complete(thread.getReturnCode(), thread.getTerminatingException());
                }
            });
        } catch (ShellException ex) {
            shell.getJobTable().removeJob(job);
            throw ex;
        } catch (RuntimeException ex) {
            shell.getJobTable().removeJob(job);
            throw ex;
        }
        return 0;
    }

    private int runBackgroundOnPlainThread(final CommandShell shell,
            final CommandLine commandLine, final Job job) {
        Thread thread = new Thread(new Runnable() {
            public void run() {
                int rc = 0;
                Throwable failure = null;
                try {
                    rc = shell.invoke(commandLine, null,
                            shell.getShellState().getEnvironment());
                } catch (Throwable ex) {
                    failure = ex;
                    rc = 1;
                    shell.diagnose(ex, commandLine);
                } finally {
                    job.complete(rc, failure);
                }
            }
        }, "background:" + commandLine.getCommandName());
        try {
            thread.start();
        } catch (RuntimeException ex) {
            shell.getJobTable().removeJob(job);
            throw ex;
        }
        return 0;
    }

    protected static boolean isCommentToken(CommandLine.Token token) {
        return token.text.length() == 0 && token.tokenType == LITERAL;
    }

    protected static boolean hasRemainingToken(Tokenizer tokenizer) {
        int saved = tokenizer.tell();
        boolean found = false;
        while (tokenizer.hasNext()) {
            if (!isCommentToken(tokenizer.next())) {
                found = true;
                break;
            }
        }
        tokenizer.seek(saved);
        return found;
    }

    private CommandLine doParseCommandLine(String line) throws ShellException {
        Tokenizer tokenizer = new Tokenizer(line);
        List<SequenceEntry> sequence = parseSequence(tokenizer, true);
        if (sequence.isEmpty()) {
            return null;
        }
        return sequence.get(sequence.size() - 1).commandLine;
    }

    /**
     * Split the token stream into a sequence of commands separated by
     * '&&', '||' and ';' operators, with POSIX shell compatible semantics:
     * '&&' executes the next command only if the previous return code is zero,
     * '||' executes the next command only if the previous return code is non-zero,
     * and ';' always executes the next command.  Operators are left-associative.
     * A trailing standalone '&' ({@link #AMP}) marks the last command in the
     * sequence as a background command; a standalone '&' anywhere else is a
     * syntax error.  Unless we are completing, the argument tokens of each command have
     * their pathname patterns expanded (see {@link #expandPathPatterns}).
     *
     * @param tokenizer the token source
     * @param completing if {@code true}, a trailing operator is not an error;
     *        the incomplete trailing sequence entry is simply omitted.
     * @return the parsed command sequence (possibly empty)
     * @throws ShellException on syntax errors
     */
    protected List<SequenceEntry> parseSequence(Tokenizer tokenizer, boolean completing)
        throws ShellException {
        List<SequenceEntry> res = new ArrayList<SequenceEntry>();
        List<CommandLine.Token> tokenList = new LinkedList<CommandLine.Token>();
        CommandLine.Token commandToken = null;
        String pendingOp = null;
        boolean expectCommand = true;
        boolean background = false;
        while (tokenizer.hasNext()) {
            CommandLine.Token token = tokenizer.next();
            if (token.tokenType == SPECIAL) {
                if (AND_IF.equals(token.text) || OR_IF.equals(token.text) || SEMI.equals(token.text)) {
                    if (expectCommand) {
                        if (!completing) {
                            throw new ShellSyntaxException("Misplaced '" + token.text +
                                    "': expected a command name");
                        } else {
                            // When completing, ignore a misplaced operator.
                            continue;
                        }
                    }
                    CommandLine.Token[] argTokens =
                            tokenList.toArray(new CommandLine.Token[tokenList.size()]);
                    res.add(new SequenceEntry(
                            new CommandLine(commandToken,
                                    completing ? argTokens : expandPathPatterns(argTokens), null),
                            pendingOp));
                    tokenList.clear();
                    commandToken = null;
                    pendingOp = token.text;
                    expectCommand = true;
                    if (!tokenizer.hasNext()) {
                        if (!completing) {
                            throw new ShellSyntaxException("no command after '" + token.text + "'");
                        }
                        // When completing, a trailing operator just means the
                        // next command is empty; omit it and stop.
                        break;
                    }
                    continue;
                } else if (AMP.equals(token.text)) {
                    if (expectCommand) {
                        if (!completing) {
                            throw new ShellSyntaxException("Misplaced '" + token.text +
                                    "': expected a command name");
                        } else {
                            continue;
                        }
                    }
                    if (hasRemainingToken(tokenizer)) {
                        throw new ShellSyntaxException(
                                "unsupported '&' in middle of a command: " +
                                "'&' is only supported at the end of a command line");
                    }
                    background = true;
                    break;
                } else {
                    throw new ShellSyntaxException("unrecognized symbol: '" + token.text + "'");
                }
            } else {
                if (expectCommand) {
                    commandToken = token;
                    expectCommand = false;
                } else {
                    tokenList.add(token);
                }
            }
        }
        if (!expectCommand) {
            CommandLine.Token[] argTokens =
                    tokenList.toArray(new CommandLine.Token[tokenList.size()]);
            CommandLine cmdLine = new CommandLine(commandToken,
                    completing ? argTokens : expandPathPatterns(argTokens), null);
            cmdLine.setArgumentAnticipated(tokenizer.whitespaceAfterLast());
            res.add(new SequenceEntry(cmdLine, pendingOp, background));
        }
        return res;
    }

    /**
     * The pathname pattern flags used for argument expansion.  The quoting
     * and escaping flags are omitted because the tokenizer has already
     * processed quotes and backslash escapes; only '*', '?' and character
     * classes need to be recognized at this point.
     */
    protected static final int EXPANSION_FLAGS = PathnamePattern.SORT_MATCHES
            | PathnamePattern.HIDE_DOT_FILENAMES
            | PathnamePattern.INCLUDE_DOT_AND_DOTDOT
            | PathnamePattern.CHARACTER_CLASSES;

    /**
     * Expand any pathname patterns in a set of command line argument tokens.
     * Expansion uses the current directory as the base for relative patterns,
     * exactly as the bjorne interpreter does.  Tokens that were quoted or
     * that contain escaped pattern meta-characters are left alone, and a
     * pattern that matches nothing is passed through unexpanded.
     *
     * @param tokens the argument tokens of a command line
     * @return the argument tokens, with pathname patterns replaced by the
     *         matching pathnames
     */
    protected static CommandLine.Token[] expandPathPatterns(CommandLine.Token[] tokens) {
        List<CommandLine.Token> res = new ArrayList<CommandLine.Token>(tokens.length);
        for (CommandLine.Token token : tokens) {
            expandPathPattern(token, res);
        }
        return res.toArray(new CommandLine.Token[res.size()]);
    }

    private static void expandPathPattern(CommandLine.Token token,
            List<CommandLine.Token> res) {
        String text = token.text;
        if (token.tokenType != LITERAL || !PathnamePattern.isPattern(text, EXPANSION_FLAGS)) {
            res.add(token);
            return;
        }
        LinkedList<String> paths;
        try {
            paths = PathnamePattern.compilePathPattern(text, EXPANSION_FLAGS)
                    .expand(new File("."));
        } catch (IllegalArgumentException ex) {
            res.add(token);
            return;
        }
        if (paths.isEmpty()) {
            res.add(token);
        } else {
            for (String path : paths) {
                res.add(new CommandLine.Token(path, token.tokenType, token.start, token.end));
            }
        }
    }

    /**
     * A single command in a '&&' / '||' / ';' sequence, together with the
     * operator that precedes it ({@code null} for the first command).
     */
    protected static class SequenceEntry {
        public final CommandLine commandLine;
        public final String operatorBefore;
        public final boolean background;

        public SequenceEntry(CommandLine commandLine, String operatorBefore) {
            this(commandLine, operatorBefore, false);
        }

        public SequenceEntry(CommandLine commandLine, String operatorBefore, boolean background) {
            this.commandLine = commandLine;
            this.operatorBefore = operatorBefore;
            this.background = background;
        }
    }

    @Override
    public String escapeWord(String word) {
        return escapeWord(word, false);
    }

    protected String escapeWord(String word, boolean escapeRedirects) {
        final int len = word.length();
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            char ch = word.charAt(i);
            switch (ch) {
                case ESCAPE_B:
                    sb.append(ESCAPE_CHAR).append(B); 
                    break;
                case ESCAPE_N:
                    sb.append(ESCAPE_CHAR).append(N); 
                    break;
                case ESCAPE_R:
                    sb.append(ESCAPE_CHAR).append(R); 
                    break;
                case ESCAPE_T:
                    sb.append(ESCAPE_CHAR).append(T); 
                    break;
                case ESCAPE_CHAR:
                    sb.append(ESCAPE_CHAR).append(ESCAPE_CHAR); 
                    break;
                case FULL_ESCAPE_CHAR:
                    sb.append(ESCAPE_CHAR).append(FULL_ESCAPE_CHAR); 
                    break;
                case QUOTE_CHAR:
                    sb.append(ESCAPE_CHAR).append(QUOTE_CHAR); 
                    break;
                case COMMENT_CHAR:
                    sb.append(ESCAPE_CHAR).append(COMMENT_CHAR); 
                    break;
                case SPACE_CHAR:
                    sb.append(ESCAPE_CHAR).append(SPACE_CHAR); 
                    break;
                case AMP_CHAR:
                case SEMI_CHAR:
                case PIPE_CHAR:
                    // '&', ';' and '|' can introduce operators ('&&', '||', ';'),
                    // so always escape them.  (A single '|' is literal in this
                    // interpreter, but escaping it is harmless and keeps an
                    // escaped '||' from re-parsing as an operator.)
                    sb.append(ESCAPE_CHAR).append(ch);
                    break;
                case SEND_OUTPUT_TO_CHAR:
                    if (escapeRedirects) {
                        sb.append(ESCAPE_CHAR).append(SEND_OUTPUT_TO_CHAR); 
                    } else {
                        sb.append(SEND_OUTPUT_TO_CHAR);
                    }
                    break;
                case GET_INPUT_FROM_CHAR:
                    if (escapeRedirects) {
                        sb.append(ESCAPE_CHAR).append(GET_INPUT_FROM_CHAR); 
                    } else {
                        sb.append(GET_INPUT_FROM_CHAR);
                    }
                    break;
                default:
                    sb.append(ch);
            }
        }
        return sb.toString();
    }

    /**
     * Get and expand the default command prompt.
     */
    public String getPrompt(CommandShell shell, boolean continuation) {
        String prompt = shell.getProperty(CommandShell.PROMPT_PROPERTY_NAME);
        final StringBuffer result = new StringBuffer();
        boolean commandMode = false;
        StringReader reader = new StringReader(prompt);
        int i;
        try {
            while ((i = reader.read()) != -1) {
                char c = (char) i;
                if (commandMode) {
                    switch (c) {
                        case 'P':
                            result.append(new File(System.getProperty(CommandShell.DIRECTORY_PROPERTY_NAME, "")));
                            break;
                        case 'G':
                            result.append("> ");
                            break;
                        case 'D':
                            final Date now = new Date();
                            DateFormat.getDateTimeInstance().format(now, result, null);
                            break;
                        default:
                            result.append(c);
                    }
                    commandMode = false;
                } else {
                    switch (c) {
                        case '$':
                            commandMode = true;
                            break;
                        default:
                            result.append(c);
                    }
                }
            }
        } catch (IOException ex) {
            // A StringReader shouldn't give an IOException unless we close it ... which we don't!
            LOG.error("Impossible", ex);
        }
        return result.toString();
    }
    
    @Override
    public boolean supportsMultiline() {
        return false;
    }

    /**
     * A simple command line tokenizer for the 'built-in' interpreters. It
     * understands quoting, some '\' escapes, and (depending on constructor
     * flags) certain "special" symbols.
     */
    protected static class Tokenizer implements SymbolSource<CommandLine.Token> {
        private int pos = 0;
        private final ArrayList<CommandLine.Token> tokens =
                new ArrayList<Token>(8);
        private boolean whiteSpaceAfterLast;

        /**
         * Instantiate a command line tokenizer for a given input String.
         * 
         * @param line the input String.
         * @param flags flags controlling the tokenization.
         * @throws ShellException 
         */
        public Tokenizer(String line, int flags) throws ShellSyntaxException {
            tokenize(line, flags);
        }

        public Tokenizer(String line) throws ShellSyntaxException {
            this(line, 0);
        }

        /**
         * Returns if there are no more tokens to return.
         * 
         * @return <code>true</code> if there is another token;
         *         <code>false</code> otherwise
         */
        public boolean hasNext() {
            return pos < tokens.size();
        }

        /**
         * Extract the next token string and return it.
         * 
         * @return the next token
         */
        public CommandLine.Token next() throws NoSuchElementException {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            return tokens.get(pos++);
        }

        private static boolean isDigit(char c) {
            return c >= '0' && c <= '9';
        }

        private static boolean isFdDupDelimiter(String s, int pos) {
            if (pos >= s.length()) {
                return true;
            }
            char c = s.charAt(pos);
            return c == SPACE_CHAR || c == SEMI_CHAR || c == PIPE_CHAR
                    || c == AMP_CHAR || c == SEND_OUTPUT_TO_CHAR
                    || c == GET_INPUT_FROM_CHAR;
        }

        private static int fdRedirectEnd(String s, int pos) {
            int len = s.length();
            int i = pos;
            while (i < len && isDigit(s.charAt(i))) {
                i++;
            }
            if (i > pos) {
                if (i >= len) {
                    return -1;
                }
                char op = s.charAt(i);
                if (op != SEND_OUTPUT_TO_CHAR && op != GET_INPUT_FROM_CHAR) {
                    return -1;
                }
                int j = i + 1;
                if (op == SEND_OUTPUT_TO_CHAR && j < len
                        && s.charAt(j) == SEND_OUTPUT_TO_CHAR) {
                    return j + 1;
                }
                if (j < len && s.charAt(j) == AMP_CHAR && j + 1 < len) {
                    char target = s.charAt(j + 1);
                    if (target == '-' && isFdDupDelimiter(s, j + 2)) {
                        return j + 2;
                    }
                    if (isDigit(target)) {
                        int k = j + 1;
                        while (k < len && isDigit(s.charAt(k))) {
                            k++;
                        }
                        if (isFdDupDelimiter(s, k)) {
                            return k;
                        }
                    }
                }
                return j;
            }
            if (i + 2 < len
                    && (s.charAt(i) == SEND_OUTPUT_TO_CHAR
                            || s.charAt(i) == GET_INPUT_FROM_CHAR)
                    && s.charAt(i + 1) == AMP_CHAR) {
                char target = s.charAt(i + 2);
                if (target == '-' && isFdDupDelimiter(s, i + 3)) {
                    return i + 3;
                }
                if (isDigit(target)) {
                    int k = i + 2;
                    while (k < len && isDigit(s.charAt(k))) {
                        k++;
                    }
                    if (isFdDupDelimiter(s, k)) {
                        return k;
                    }
                }
            }
            return -1;
        }

        private void tokenize(String s, int flags) throws ShellSyntaxException {
            int pos = 0;

            while (true) {
                // Skip spaces before start of token
                whiteSpaceAfterLast = false;
                while (pos < s.length() && s.charAt(pos) == SPACE_CHAR) {
                    pos++;
                    whiteSpaceAfterLast = true;
                }
                if (pos >= s.length()) {
                    break;
                }

                if ((flags & REDIRECTS_FLAG) != 0) {
                    int fdEnd = fdRedirectEnd(s, pos);
                    if (fdEnd >= 0) {
                        tokens.add(new CommandLine.Token(s.substring(pos, fdEnd),
                                SPECIAL, pos, fdEnd));
                        pos = fdEnd;
                        continue;
                    }
                }

                // Parse a token
                boolean inFullEscape = false;
                boolean inQuote = false;
                int type = LITERAL;
                int start = pos;
                StringBuilder token = new StringBuilder(5);
                char currentChar;
                boolean finished = false;

                while (!finished && pos < s.length()) {
                    currentChar = s.charAt(pos++);

                    switch (currentChar) {
                        case ESCAPE_CHAR:
                            if (pos >= s.length()) {
                                throw new ShellSyntaxException(
                                    "escape char ('\\') not followed by a character");
                            }
                            char ch;
                            switch (ch = s.charAt(pos++)) {
                                case N:
                                    token.append(ESCAPE_N);
                                    break;
                                case B:
                                    token.append(ESCAPE_B);
                                    break;
                                case R:
                                    token.append(ESCAPE_R);
                                    break;
                                case T:
                                    token.append(ESCAPE_T);
                                    break;
                                default:
                                    token.append(ch);
                            }
                            // An escaped pathname pattern meta-character must
                            // not be expanded, so mark the token as 'quoted'.
                            switch (ch) {
                                case '*':
                                case '?':
                                case '[':
                                case ']':
                                    type |= STRING;
                                    break;
                                default:
                            }
                            break;

                        case FULL_ESCAPE_CHAR:
                            if (inQuote) {
                                token.append(currentChar);
                            } else {
                                inFullEscape = !inFullEscape; // just a toggle
                                type = STRING;
                                if (!inFullEscape) {
                                    type |= CLOSED;
                                }
                            }
                            break;
                        case QUOTE_CHAR:
                            if (inFullEscape) {
                                token.append(currentChar);
                            } else {
                                inQuote = !inQuote;
                                type = STRING;
                                if (!inQuote) {
                                    type |= CLOSED;
                                }
                            }
                            break;
                        case SPACE_CHAR:
                            if (inFullEscape || inQuote) {
                                token.append(currentChar);
                            } else {
                                if (token.length() != 0) { // don't return an empty
                                    // token
                                    finished = true;
                                    pos--; // to return trailing space as empty
                                    // last
                                    // token
                                }
                            }
                            break;
                        case COMMENT_CHAR:
                            if (inFullEscape || inQuote) {
                                token.append(currentChar);
                            } else {
                                finished = true;
                                pos = s.length(); // ignore EVERYTHING
                            }
                            break;
                        case GET_INPUT_FROM_CHAR:
                        case SEND_OUTPUT_TO_CHAR:
                            if (inFullEscape || inQuote ||
                                    (flags & REDIRECTS_FLAG) == 0) {
                                token.append(currentChar);
                            } else {
                                finished = true;
                                if (token.length() == 0) {
                                    token.append(currentChar);
                                    if (currentChar == SEND_OUTPUT_TO_CHAR &&
                                            pos < s.length() &&
                                            s.charAt(pos) == SEND_OUTPUT_TO_CHAR) {
                                        token.append(s.charAt(pos++));
                                    }
                                    type = SPECIAL;
                                } else {
                                    pos--; // the special character terminates the
                                    // literal.
                                }
                            }
                            break;
                        case PIPE_CHAR:
                            if (inFullEscape || inQuote) {
                                token.append(currentChar);
                            } else if (pos < s.length() && s.charAt(pos) == PIPE_CHAR) {
                                // '||' is always an operator, even without REDIRECTS_FLAG
                                finished = true;
                                if (token.length() == 0) {
                                    token.append(currentChar);
                                    token.append(s.charAt(pos++));
                                    type = SPECIAL;
                                } else {
                                    pos--; // the operator terminates the literal.
                                }
                            } else if ((flags & REDIRECTS_FLAG) == 0) {
                                token.append(currentChar);
                            } else {
                                finished = true;
                                if (token.length() == 0) {
                                    token.append(currentChar);
                                    type = SPECIAL;
                                } else {
                                    pos--; // the special character terminates the
                                    // literal.
                                }
                            }
                            break;
                        case AMP_CHAR:
                            if (inFullEscape || inQuote) {
                                token.append(currentChar);
                            } else if (pos < s.length() && s.charAt(pos) == AMP_CHAR) {
                                // '&&' is always an operator.  A single '&' is kept
                                // as a literal character when embedded in a word for
                                // backward compatibility (e.g. URLs containing '&');
                                // a standalone trailing '&' is background execution.
                                finished = true;
                                if (token.length() == 0) {
                                    token.append(currentChar);
                                    token.append(s.charAt(pos++));
                                    type = SPECIAL;
                                } else {
                                    pos--; // the operator terminates the literal.
                                }
                            } else if (token.length() == 0) {
                                // A standalone '&' (not part of '&&' and not embedded
                                // in a word) is emitted as SPECIAL so the parser can
                                // handle it as a background operator.  Embedded '&'
                                // (e.g. in URLs) and escaped / quoted '&' stay literal.
                                finished = true;
                                token.append(currentChar);
                                type = SPECIAL;
                            } else {
                                token.append(currentChar);
                            }
                            break;
                        case SEMI_CHAR:
                            if (inFullEscape || inQuote) {
                                token.append(currentChar);
                            } else {
                                finished = true;
                                if (token.length() == 0) {
                                    token.append(currentChar);
                                    type = SPECIAL;
                                } else {
                                    pos--; // the special character terminates the
                                    // literal.
                                }
                            }
                            break;
                        default:
                            token.append(currentChar);
                    }
                }
                tokens.add(new CommandLine.Token(token.toString(), type, start, pos));
            }
        }

        /**
         * This operation it not supported.
         */
        public void remove() {
            throw new UnsupportedOperationException("remove");
        }

        /**
         * Return the Token returned by the last successful call to next().
         * 
         * @return the last token.
         */
        public CommandLine.Token last() {
            return tokens.get(pos - 1);
        }

        public Token peek() throws NoSuchElementException {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            return tokens.get(pos + 1);
        }

        public void seek(int pos) throws NoSuchElementException {
            if (pos < 0 || pos > tokens.size()) {
                throw new NoSuchElementException();
            }
            this.pos = pos;
        }

        public int tell() {
            return pos;
        }

        public boolean whitespaceAfterLast() {
            return whiteSpaceAfterLast;
        }
    }
}
