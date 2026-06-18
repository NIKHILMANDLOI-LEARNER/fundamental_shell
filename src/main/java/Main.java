import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Scanner;
import java.util.concurrent.TimeUnit;

public class Main {
    private static String currentDir = System.getProperty("user.dir");
    private static List<Job> activeJobs = new ArrayList<>();

    static class Job {
        int id;
        long pid;
        String command;
        String status;
        Process process;

        Job(int id, long pid, String command, String status, Process process) {
            this.id = id;
            this.pid = pid;
            this.command = command;
            this.status = status;
            this.process = process;
        }
    }

    static class CommandInfo {
        List<String> args = new ArrayList<>();
        String stdoutFile = null;
        boolean appendStdout = false;
        String stderrFile = null;
        boolean appendStderr = false;
    }

    public static void main(String[] args) throws Exception {
        Scanner sc = new Scanner(System.in);

        while (true) {
            reapFinishedJobs(false, System.out);
            
            System.out.print("$ ");
            System.out.flush();
            
            if (!sc.hasNextLine()) {
                break;
            }
            
            String input = sc.nextLine();
            if (input == null) break;
            input = input.trim();
            if (input.isEmpty()) {
                continue;
            }

            List<String> argsList = parseCommandLine(input);
            if (argsList.isEmpty()) {
                continue;
            }

            boolean isBackground = false;
            if (argsList.get(argsList.size() - 1).equals("&")) {
                isBackground = true;
                argsList.remove(argsList.size() - 1);
            }

            if (argsList.isEmpty()) {
                continue;
            }

            List<List<String>> pipelineParts = new ArrayList<>();
            List<String> currentPart = new ArrayList<>();
            for (String arg : argsList) {
                if (arg.equals("|")) {
                    pipelineParts.add(currentPart);
                    currentPart = new ArrayList<>();
                } else {
                    currentPart.add(arg);
                }
            }
            pipelineParts.add(currentPart);

            if (pipelineParts.size() > 1) {
                executePipeline(pipelineParts, input, isBackground);
            } else {
                handleSingleCommand(pipelineParts.get(0), input, isBackground);
            }
        }
        sc.close();
    }

    private static void handleSingleCommand(List<String> tokens, String fullInput, boolean isBackground) throws Exception {
        CommandInfo info = parseRedirections(tokens);
        if (info.args.isEmpty()) return;

        String command = info.args.get(0);
        PrintStream originalOut = System.out;
        PrintStream originalErr = System.err;
        PrintStream redirectedOut = null;
        PrintStream redirectedErr = null;

        try {
            if (info.stdoutFile != null) {
                File file = new File(info.stdoutFile);
                if (file.getParentFile() != null) file.getParentFile().mkdirs();
                redirectedOut = new PrintStream(new FileOutputStream(file, info.appendStdout));
                System.setOut(redirectedOut);
            }
            if (info.stderrFile != null) {
                File file = new File(info.stderrFile);
                if (file.getParentFile() != null) file.getParentFile().mkdirs();
                redirectedErr = new PrintStream(new FileOutputStream(file, info.appendStderr));
                System.setErr(redirectedErr);
            }

            if (command.equals("exit")) {
                System.exit(0);
            } 
            else if (isBuiltin(command)) {
                executeBuiltin(command, info.args, System.in, System.out, System.err, false);
            }
            else {
                String fullPath = getPathFromEnv(command);
                if (fullPath != null) {
                    Process p = executeExternalProgram(info, isBackground);
                    if (isBackground && p != null) {
                        int jobId = getSmallestAvailableJobId();
                        int lastAmp = fullInput.lastIndexOf('&');
                        String jobCommand = (lastAmp != -1) ? fullInput.substring(0, lastAmp).trim() : fullInput;
                        activeJobs.add(new Job(jobId, p.pid(), jobCommand, "Running", p));
                        originalOut.println("[" + jobId + "] " + p.pid());
                    }
                } else {
                    System.err.println(command + ": command not found");
                }
            }
        } finally {
            if (redirectedOut != null) redirectedOut.close();
            if (redirectedErr != null) redirectedErr.close();
            System.setOut(originalOut);
            System.setErr(originalErr);
        }
    }

    private static void executePipeline(List<List<String>> parts, String fullInput, boolean isBackground) {
        int N = parts.size();
        PipedOutputStream[] pipesOut = new PipedOutputStream[N - 1];
        PipedInputStream[] pipesIn = new PipedInputStream[N - 1];
        for (int i = 0; i < N - 1; i++) {
            try {
                pipesOut[i] = new PipedOutputStream();
                pipesIn[i] = new PipedInputStream(pipesOut[i]);
            } catch (IOException e) {
                System.err.println("Error creating pipes: " + e.getMessage());
                return;
            }
        }

        List<Process> processes = new ArrayList<>();
        List<Thread> threads = new ArrayList<>();

        for (int i = 0; i < N; i++) {
            List<String> part = parts.get(i);
            CommandInfo info = parseRedirections(part);
            if (info.args.isEmpty()) continue;

            String command = info.args.get(0);

            // Determine inputs and outputs
            InputStream in = (i == 0) ? System.in : pipesIn[i - 1];
            OutputStream out;
            if (i == N - 1) {
                if (info.stdoutFile != null) {
                    try {
                        File file = new File(info.stdoutFile);
                        if (file.getParentFile() != null) file.getParentFile().mkdirs();
                        out = new FileOutputStream(file, info.appendStdout);
                    } catch (IOException e) {
                        System.err.println("Error opening stdout file: " + e.getMessage());
                        return;
                    }
                } else {
                    out = System.out;
                }
            } else {
                out = pipesOut[i];
            }

            OutputStream err;
            if (info.stderrFile != null) {
                try {
                    File file = new File(info.stderrFile);
                    if (file.getParentFile() != null) file.getParentFile().mkdirs();
                    err = new FileOutputStream(file, info.appendStderr);
                } catch (IOException e) {
                    System.err.println("Error opening stderr file: " + e.getMessage());
                    return;
                }
            } else {
                err = System.err;
            }

            if (isBuiltin(command)) {
                // Run builtin in a separate thread
                InputStream finalIn = in;
                OutputStream finalOut = out;
                OutputStream finalErr = err;
                Thread t = new Thread(() -> {
                    try {
                        PrintStream psOut = (finalOut instanceof PrintStream) ? (PrintStream) finalOut : new PrintStream(finalOut);
                        PrintStream psErr = (finalErr instanceof PrintStream) ? (PrintStream) finalErr : new PrintStream(finalErr);
                        executeBuiltin(command, info.args, finalIn, psOut, psErr, true);
                        psOut.flush();
                        psErr.flush();
                    } finally {
                        // Close finalIn if it's a pipe stream
                        if (finalIn != System.in) {
                            try { finalIn.close(); } catch (IOException e) {}
                        }
                        // Close finalOut if it's a pipe stream or a file stream
                        if (finalOut != System.out) {
                            try { finalOut.close(); } catch (IOException e) {}
                        }
                        // Close finalErr if it's a pipe stream or a file stream
                        if (finalErr != System.err) {
                            try { finalErr.close(); } catch (IOException e) {}
                        }
                    }
                });
                t.start();
                threads.add(t);
            } else {
                // External command
                String fullPath = getPathFromEnv(command);
                if (fullPath == null) {
                    System.err.println(command + ": command not found");
                    // Close streams to unblock other commands in pipeline
                    if (in != System.in) {
                        try { in.close(); } catch (IOException e) {}
                    }
                    if (out != System.out) {
                        try { out.close(); } catch (IOException e) {}
                    }
                    if (err != System.err) {
                        try { err.close(); } catch (IOException e) {}
                    }
                    continue;
                }

                try {
                    ProcessBuilder pb = new ProcessBuilder(getExecutionArgs(info.args));
                    pb.directory(new File(currentDir));

                    // Set up redirections for the Process
                    if (i == 0) {
                        pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
                    } else {
                        pb.redirectInput(ProcessBuilder.Redirect.PIPE);
                    }

                    if (i == N - 1) {
                        if (info.stdoutFile != null) {
                            File file = new File(info.stdoutFile);
                            pb.redirectOutput(info.appendStdout ? ProcessBuilder.Redirect.appendTo(file) : ProcessBuilder.Redirect.to(file));
                        } else {
                            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                        }
                    } else {
                        pb.redirectOutput(ProcessBuilder.Redirect.PIPE);
                    }

                    if (info.stderrFile != null) {
                        File file = new File(info.stderrFile);
                        pb.redirectError(info.appendStderr ? ProcessBuilder.Redirect.appendTo(file) : ProcessBuilder.Redirect.to(file));
                    } else {
                        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                    }

                    Process p = pb.start();
                    processes.add(p);

                    // If i > 0, we need to copy pipesIn[i - 1] to process's stdin
                    if (i > 0) {
                        copyStreamAsync(pipesIn[i - 1], p.getOutputStream(), true);
                    }

                    // If i < N - 1, we need to copy process's stdout to pipesOut[i]
                    if (i < N - 1) {
                        copyStreamAsync(p.getInputStream(), pipesOut[i], true);
                    }

                } catch (Exception e) {
                    System.err.println("Error starting process " + command + ": " + e.getMessage());
                }
            }
        }

        if (isBackground) {
            // Retrieve the last process if any, otherwise dummy process
            Process lastProcess = processes.isEmpty() ? null : processes.get(processes.size() - 1);
            if (lastProcess == null) {
                try {
                    lastProcess = new ProcessBuilder("true").start();
                } catch (IOException e) {}
            }
            if (lastProcess != null) {
                int jobId = getSmallestAvailableJobId();
                int lastAmp = fullInput.lastIndexOf('&');
                String jobCommand = (lastAmp != -1) ? fullInput.substring(0, lastAmp).trim() : fullInput;
                activeJobs.add(new Job(jobId, lastProcess.pid(), jobCommand, "Running", lastProcess));
                System.out.println("[" + jobId + "] " + lastProcess.pid());
            }
        } else {
            // Wait for all started processes and threads to complete
            for (Process p : processes) {
                try {
                    p.waitFor();
                } catch (InterruptedException e) {}
            }
            for (Thread t : threads) {
                try {
                    t.join();
                } catch (InterruptedException e) {}
            }
        }
    }

    private static CommandInfo parseRedirections(List<String> tokens) {
        CommandInfo info = new CommandInfo();
        for (int i = 0; i < tokens.size(); i++) {
            String arg = tokens.get(i);
            if (arg.equals(">") || arg.equals("1>")) {
                if (i + 1 < tokens.size()) info.stdoutFile = tokens.get(++i);
            } else if (arg.equals(">>") || arg.equals("1>>")) {
                if (i + 1 < tokens.size()) { info.stdoutFile = tokens.get(++i); info.appendStdout = true; }
            } else if (arg.equals("2>")) {
                if (i + 1 < tokens.size()) info.stderrFile = tokens.get(++i);
            } else if (arg.equals("2>>")) {
                if (i + 1 < tokens.size()) { info.stderrFile = tokens.get(++i); info.appendStderr = true; }
            } else {
                info.args.add(arg);
            }
        }
        return info;
    }

    private static int getSmallestAvailableJobId() {
        int id = 1;
        while (true) {
            boolean used = false;
            for (Job j : activeJobs) {
                if (j.id == id) { used = true; break; }
            }
            if (!used) return id;
            id++;
        }
    }

    private static void reapFinishedJobs(boolean listAll, PrintStream out) {
        List<Job> toRemove = new ArrayList<>();
        for (Job job : activeJobs) {
            if (job.status.equals("Running")) {
                try {
                    if (job.process.waitFor(50, TimeUnit.MILLISECONDS)) job.status = "Done";
                } catch (InterruptedException e) {}
                if (!job.process.isAlive()) job.status = "Done";
            }
        }

        List<Job> jobsToPrint = new ArrayList<>();
        for (Job job : activeJobs) {
            if (listAll || job.status.equals("Done")) jobsToPrint.add(job);
        }

        Collections.sort(jobsToPrint, Comparator.comparingInt(j -> j.id));

        for (Job job : jobsToPrint) {
            int index = activeJobs.indexOf(job);
            String marker = (index == activeJobs.size() - 1) ? "+" : (index == activeJobs.size() - 2 ? "-" : " ");
            String statusPadded = String.format("%-24s", job.status);
            String cmdToPrint = job.command + (job.status.equals("Running") ? " &" : "");
            out.println("[" + job.id + "]" + marker + "  " + statusPadded + cmdToPrint);
            if (job.status.equals("Done")) toRemove.add(job);
        }
        activeJobs.removeAll(toRemove);
    }

    private static boolean isBuiltin(String cmd) {
        return cmd.equals("echo") || cmd.equals("type") || cmd.equals("exit") || cmd.equals("pwd") || cmd.equals("cd") || cmd.equals("jobs");
    }

    private static List<String> parseCommandLine(String input) {
        List<String> args = new ArrayList<>();
        StringBuilder currentArg = new StringBuilder();
        boolean inSingleQuotes = false, inDoubleQuotes = false, hasContent = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '\\' && !inSingleQuotes && !inDoubleQuotes) {
                if (i + 1 < input.length()) { currentArg.append(input.charAt(++i)); hasContent = true; }
            } else if (c == '\'' && !inDoubleQuotes) {
                inSingleQuotes = !inSingleQuotes; hasContent = true;
            } else if (c == '"' && !inSingleQuotes) {
                inDoubleQuotes = !inDoubleQuotes; hasContent = true;
            } else if (inSingleQuotes) {
                currentArg.append(c); hasContent = true;
            } else if (inDoubleQuotes) {
                if (c == '\\' && i + 1 < input.length()) {
                    char next = input.charAt(i + 1);
                    if (next == '"' || next == '\\' || next == '$' || next == '`') { currentArg.append(next); i++; }
                    else currentArg.append(c);
                } else currentArg.append(c);
                hasContent = true;
            } else if (Character.isWhitespace(c)) {
                if (hasContent) { args.add(currentArg.toString()); currentArg.setLength(0); hasContent = false; }
            } else if (c == '>') {
                if (hasContent) { args.add(currentArg.toString()); currentArg.setLength(0); hasContent = false; }
                if (i + 1 < input.length() && input.charAt(i + 1) == '>') { args.add(">>"); i++; } else args.add(">");
            } else if (c == '&' && !inSingleQuotes && !inDoubleQuotes) {
                if (hasContent) { args.add(currentArg.toString()); currentArg.setLength(0); hasContent = false; }
                args.add("&");
            } else if (c == '|') {
                if (hasContent) { args.add(currentArg.toString()); currentArg.setLength(0); hasContent = false; }
                args.add("|");
            } else if ((c == '1' || c == '2') && !hasContent && i + 1 < input.length() && input.charAt(i + 1) == '>') {
                String op = c + ">"; i++;
                if (i + 1 < input.length() && input.charAt(i + 1) == '>') { op += ">"; i++; }
                args.add(op);
            } else {
                currentArg.append(c); hasContent = true;
            }
        }
        if (hasContent) args.add(currentArg.toString());
        return args;
    }

    private static String getPathFromEnv(String targetCmd) {
        if (targetCmd.contains("/") || targetCmd.contains(File.separator)) {
            File f = new File(targetCmd);
            if (!f.isAbsolute()) f = new File(currentDir, targetCmd);
            if (f.exists() && f.isFile() && f.canExecute()) {
                try { return f.getCanonicalPath(); } catch (IOException e) { return f.getAbsolutePath(); }
            }
            return null;
        }
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null) return null;
        for (String dir : pathEnv.split(File.pathSeparator)) {
            File file = new File(dir, targetCmd);
            if (file.exists() && file.isFile() && file.canExecute()) return file.getAbsolutePath();
        }
        return null;
    }

    private static void executeBuiltin(String command, List<String> args, InputStream in, PrintStream out, PrintStream err, boolean inPipeline) {
        if (command.equals("exit")) {
            return;
        } 
        else if (command.equals("echo")) {
            for (int i = 1; i < args.size(); i++) {
                out.print(args.get(i));
                if (i < args.size() - 1) out.print(" ");
            }
            out.println();
        } 
        else if (command.equals("pwd")) {
            out.println(currentDir);
        }
        else if (command.equals("cd")) {
            String targetPath = args.size() < 2 ? System.getenv("HOME") : args.get(1);
            if (targetPath == null || targetPath.isEmpty()) return;
            
            File directory;
            if (targetPath.equals("~")) {
                String homeDir = System.getenv("HOME");
                directory = new File(homeDir != null ? homeDir : "/");
            } else if (targetPath.startsWith("/")) {
                directory = new File(targetPath);
            } else {
                directory = new File(currentDir, targetPath);
            }

            if (directory.exists() && directory.isDirectory()) {
                if (!inPipeline) {
                    try {
                        currentDir = directory.getCanonicalPath();
                    } catch (IOException e) {
                        currentDir = directory.getAbsolutePath();
                    }
                }
            } else {
                err.println("cd: " + targetPath + ": No such file or directory");
            }
        }
        else if (command.equals("type")) {
            if (args.size() < 2) {
                out.println("type: missing operand");
                return;
            }
            String targetCmd = args.get(1);
            if (isBuiltin(targetCmd)) {
                out.println(targetCmd + " is a shell builtin");
            } else {
                String fullPath = getPathFromEnv(targetCmd);
                if (fullPath != null) {
                    out.println(targetCmd + " is " + fullPath);
                } else {
                    out.println(targetCmd + ": not found");
                }
            }
        }
        else if (command.equals("jobs")) {
            reapFinishedJobs(true, out);
        }
    }

    private static void copyStreamAsync(InputStream in, OutputStream out, boolean closeOut) {
        Thread t = new Thread(() -> {
            try {
                byte[] buffer = new byte[4096];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                    out.flush();
                }
            } catch (IOException e) {
                // Ignore expected exceptions from closed pipes/streams
            } finally {
                try {
                    in.close();
                } catch (IOException e) {}
                if (closeOut) {
                    try {
                        out.close();
                    } catch (IOException e) {}
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    private static List<String> getExecutionArgs(List<String> originalArgs) {
        List<String> execArgs = new ArrayList<>();
        execArgs.add("sh");
        execArgs.add("-c");
        execArgs.add("exec \"$0\" \"$@\"");
        execArgs.addAll(originalArgs);
        return execArgs;
    }

    private static Process executeExternalProgram(CommandInfo info, boolean isBackground) {
        try {
            ProcessBuilder pb = new ProcessBuilder(getExecutionArgs(info.args));
            pb.directory(new File(currentDir));
            if (info.stdoutFile != null) {
                File file = new File(info.stdoutFile);
                if (file.getParentFile() != null) file.getParentFile().mkdirs();
                pb.redirectOutput(info.appendStdout ? ProcessBuilder.Redirect.appendTo(file) : ProcessBuilder.Redirect.to(file));
            } else pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
            if (info.stderrFile != null) {
                File file = new File(info.stderrFile);
                if (file.getParentFile() != null) file.getParentFile().mkdirs();
                pb.redirectError(info.appendStderr ? ProcessBuilder.Redirect.appendTo(file) : ProcessBuilder.Redirect.to(file));
            } else pb.redirectError(ProcessBuilder.Redirect.INHERIT);
            pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
            Process p = pb.start();
            if (!isBackground) p.waitFor();
            return p;
        } catch (Exception e) {
            System.err.println("Error executing command: " + e.getMessage());
            return null;
        }
    }
}
