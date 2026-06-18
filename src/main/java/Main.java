import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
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
            else if (command.equals("echo")) {
                for (int i = 1; i < info.args.size(); i++) {
                    System.out.print(info.args.get(i));
                    if (i < info.args.size() - 1) System.out.print(" ");
                }
                System.out.println();
            } 
            else if (command.equals("pwd")) {
                System.out.println(currentDir);
            }
            else if (command.equals("cd")) {
                String targetPath = info.args.size() < 2 ? System.getenv("HOME") : info.args.get(1);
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
                    currentDir = directory.getCanonicalPath();
                } else {
                    System.err.println("cd: " + targetPath + ": No such file or directory");
                }
            }
            else if (command.equals("type")) {
                if (info.args.size() < 2) {
                    System.out.println("type: missing operand");
                    return;
                }
                String targetCmd = info.args.get(1);
                if (isBuiltin(targetCmd)) {
                    System.out.println(targetCmd + " is a shell builtin");
                } else {
                    String fullPath = getPathFromEnv(targetCmd);
                    if (fullPath != null) {
                        System.out.println(targetCmd + " is " + fullPath);
                    } else {
                        System.out.println(targetCmd + ": not found");
                    }
                }
            }
            else if (command.equals("jobs")) {
                reapFinishedJobs(true, System.out);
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
        List<ProcessBuilder> builders = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            List<String> part = parts.get(i);
            CommandInfo info = parseRedirections(part);
            if (info.args.isEmpty()) continue;
            
            String fullPath = getPathFromEnv(info.args.get(0));
            if (fullPath == null) {
                System.err.println(info.args.get(0) + ": command not found");
                return;
            }
            
            List<String> fullArgs = new ArrayList<>(info.args);
            fullArgs.set(0, fullPath);
            ProcessBuilder pb = new ProcessBuilder(fullArgs);
            pb.directory(new File(currentDir));
            
            // First process inherits stdin
            if (i == 0) {
                pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
            }

            // Last process handles stdout redirection or inherits
            if (i == parts.size() - 1) {
                if (info.stdoutFile != null) {
                    File file = new File(info.stdoutFile);
                    if (file.getParentFile() != null) file.getParentFile().mkdirs();
                    pb.redirectOutput(info.appendStdout ? ProcessBuilder.Redirect.appendTo(file) : ProcessBuilder.Redirect.to(file));
                } else {
                    pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                }
            }

            // All processes inherit stderr unless redirected
            if (info.stderrFile != null) {
                File file = new File(info.stderrFile);
                if (file.getParentFile() != null) file.getParentFile().mkdirs();
                pb.redirectError(info.appendStderr ? ProcessBuilder.Redirect.appendTo(file) : ProcessBuilder.Redirect.to(file));
            } else {
                pb.redirectError(ProcessBuilder.Redirect.INHERIT);
            }
            
            builders.add(pb);
        }

        if (builders.isEmpty()) return;

        try {
            List<Process> processes = ProcessBuilder.startPipeline(builders);
            Process lastProcess = processes.get(processes.size() - 1);
            
            if (isBackground) {
                int jobId = getSmallestAvailableJobId();
                int lastAmp = fullInput.lastIndexOf('&');
                String jobCommand = (lastAmp != -1) ? fullInput.substring(0, lastAmp).trim() : fullInput;
                activeJobs.add(new Job(jobId, lastProcess.pid(), jobCommand, "Running", lastProcess));
                System.out.println("[" + jobId + "] " + lastProcess.pid());
            } else {
                for (Process p : processes) {
                    p.waitFor();
                }
            }
        } catch (Exception e) {
            System.err.println("Error executing pipeline: " + e.getMessage());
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

    private static Process executeExternalProgram(CommandInfo info, boolean isBackground) {
        try {
            List<String> fullArgs = new ArrayList<>(info.args);
            String fullPath = getPathFromEnv(info.args.get(0));
            if (fullPath == null) {
                System.err.println(info.args.get(0) + ": command not found");
                return null;
            }
            fullArgs.set(0, fullPath);
            ProcessBuilder pb = new ProcessBuilder(fullArgs);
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
