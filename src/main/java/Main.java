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

    public static void main(String[] args) throws Exception {
        Scanner sc = new Scanner(System.in);

        while (true) {
            // Automatic reaping before each prompt (non-blocking)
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

            // Check for background execution (& at the end)
            boolean isBackground = false;
            if (argsList.get(argsList.size() - 1).equals("&")) {
                isBackground = true;
                argsList.remove(argsList.size() - 1);
            }

            if (argsList.isEmpty()) {
                continue;
            }

            // Redirection state
            String stdoutFile = null;
            boolean appendStdout = false;
            String stderrFile = null;
            boolean appendStderr = false;
            List<String> commandArgs = new ArrayList<>();

            // Parse redirections
            for (int i = 0; i < argsList.size(); i++) {
                String arg = argsList.get(i);
                if (arg.equals(">") || arg.equals("1>")) {
                    if (i + 1 < argsList.size()) {
                        stdoutFile = argsList.get(++i);
                        appendStdout = false;
                    }
                } else if (arg.equals(">>") || arg.equals("1>>")) {
                    if (i + 1 < argsList.size()) {
                        stdoutFile = argsList.get(++i);
                        appendStdout = true;
                    }
                } else if (arg.equals("2>")) {
                    if (i + 1 < argsList.size()) {
                        stderrFile = argsList.get(++i);
                        appendStderr = false;
                    }
                } else if (arg.equals("2>>")) {
                    if (i + 1 < argsList.size()) {
                        stderrFile = argsList.get(++i);
                        appendStderr = true;
                    }
                } else {
                    commandArgs.add(arg);
                }
            }

            if (commandArgs.isEmpty()) continue;

            String command = commandArgs.get(0);
            
            PrintStream originalOut = System.out;
            PrintStream originalErr = System.err;
            PrintStream redirectedOut = null;
            PrintStream redirectedErr = null;

            try {
                if (stdoutFile != null) {
                    File file = new File(stdoutFile);
                    if (file.getParentFile() != null) file.getParentFile().mkdirs();
                    redirectedOut = new PrintStream(new FileOutputStream(file, appendStdout));
                    System.setOut(redirectedOut);
                }
                if (stderrFile != null) {
                    File file = new File(stderrFile);
                    if (file.getParentFile() != null) file.getParentFile().mkdirs();
                    redirectedErr = new PrintStream(new FileOutputStream(file, appendStderr));
                    System.setErr(redirectedErr);
                }

                if (command.equals("exit")) {
                    break;
                } 
                else if (command.equals("echo")) {
                    for (int i = 1; i < commandArgs.size(); i++) {
                        System.out.print(commandArgs.get(i));
                        if (i < commandArgs.size() - 1) {
                            System.out.print(" ");
                        }
                    }
                    System.out.println();
                } 
                else if (command.equals("pwd")) {
                    System.out.println(currentDir);
                }
                else if (command.equals("cd")) {
                    String targetPath = commandArgs.size() < 2 ? System.getenv("HOME") : commandArgs.get(1);
                    if (targetPath == null || targetPath.isEmpty()) continue;
                    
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
                    if (commandArgs.size() < 2) {
                        System.out.println("type: missing operand");
                        continue;
                    }
                    String targetCmd = commandArgs.get(1);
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
                        Process p = executeExternalProgram(commandArgs.toArray(new String[0]), stdoutFile, appendStdout, stderrFile, appendStderr, isBackground);
                        if (isBackground && p != null) {
                            int jobId = getSmallestAvailableJobId();
                            int lastAmp = input.lastIndexOf('&');
                            String jobCommand = (lastAmp != -1) ? input.substring(0, lastAmp).trim() : input;
                            
                            Job job = new Job(jobId, p.pid(), jobCommand, "Running", p);
                            activeJobs.add(job);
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
        sc.close();
    }

    private static int getSmallestAvailableJobId() {
        int id = 1;
        while (true) {
            boolean used = false;
            for (Job j : activeJobs) {
                if (j.id == id) {
                    used = true;
                    break;
                }
            }
            if (!used) return id;
            id++;
        }
    }

    private static void reapFinishedJobs(boolean listAll, PrintStream out) {
        List<Job> toRemove = new ArrayList<>();
        
        for (Job job : activeJobs) {
            if (job.status.equals("Running")) {
                if (!job.process.isAlive()) {
                    job.status = "Done";
                } else if (listAll) {
                    try {
                        if (job.process.waitFor(50, TimeUnit.MILLISECONDS)) {
                            job.status = "Done";
                        }
                    } catch (InterruptedException e) {}
                }
            }
        }

        List<Job> jobsToPrint = new ArrayList<>();
        for (Job job : activeJobs) {
            if (listAll || job.status.equals("Done")) {
                jobsToPrint.add(job);
            }
        }

        // Sort by ID for display
        Collections.sort(jobsToPrint, Comparator.comparingInt(j -> j.id));

        for (Job job : jobsToPrint) {
            // Markers are based on START order (the index in activeJobs)
            int index = activeJobs.indexOf(job);
            String marker;
            if (index == activeJobs.size() - 1) {
                marker = "+";
            } else if (index == activeJobs.size() - 2) {
                marker = "-";
            } else {
                marker = " ";
            }

            String statusPadded = String.format("%-24s", job.status);
            String cmdToPrint = job.command;
            if (job.status.equals("Running")) {
                cmdToPrint += " &";
            }
            
            out.println("[" + job.id + "]" + marker + "  " + statusPadded + cmdToPrint);

            if (job.status.equals("Done")) {
                toRemove.add(job);
            }
        }
        activeJobs.removeAll(toRemove);
    }

    private static boolean isBuiltin(String cmd) {
        return cmd.equals("echo") || cmd.equals("type") || cmd.equals("exit") || cmd.equals("pwd") || cmd.equals("cd") || cmd.equals("jobs");
    }

    private static List<String> parseCommandLine(String input) {
        List<String> args = new ArrayList<>();
        StringBuilder currentArg = new StringBuilder();
        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;
        boolean hasContent = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            if (c == '\\' && !inSingleQuotes && !inDoubleQuotes) {
                if (i + 1 < input.length()) {
                    currentArg.append(input.charAt(++i));
                    hasContent = true;
                }
            } 
            else if (c == '\'' && !inDoubleQuotes) {
                inSingleQuotes = !inSingleQuotes;
                hasContent = true;
            } 
            else if (c == '"' && !inSingleQuotes) {
                inDoubleQuotes = !inDoubleQuotes;
                hasContent = true;
            } 
            else if (inSingleQuotes) {
                currentArg.append(c);
                hasContent = true;
            } 
            else if (inDoubleQuotes) {
                if (c == '\\' && i + 1 < input.length()) {
                    char next = input.charAt(i + 1);
                    if (next == '"' || next == '\\' || next == '$' || next == '`') {
                        currentArg.append(next);
                        i++;
                    } else {
                        currentArg.append(c);
                    }
                } else {
                    currentArg.append(c);
                }
                hasContent = true;
            } 
            else if (Character.isWhitespace(c)) {
                if (hasContent) {
                    args.add(currentArg.toString());
                    currentArg.setLength(0);
                    hasContent = false;
                }
            } 
            else if (c == '>') {
                if (hasContent) {
                    args.add(currentArg.toString());
                    currentArg.setLength(0);
                    hasContent = false;
                }
                if (i + 1 < input.length() && input.charAt(i + 1) == '>') {
                    args.add(">>");
                    i++;
                } else {
                    args.add(">");
                }
            } 
            else if (c == '&' && !inSingleQuotes && !inDoubleQuotes) {
                if (hasContent) {
                    args.add(currentArg.toString());
                    currentArg.setLength(0);
                    hasContent = false;
                }
                args.add("&");
            }
            else if ((c == '1' || c == '2') && !hasContent && i + 1 < input.length() && input.charAt(i + 1) == '>') {
                String op = c + ">";
                i++;
                if (i + 1 < input.length() && input.charAt(i + 1) == '>') {
                    op += ">";
                    i++;
                }
                args.add(op);
            }
            else {
                currentArg.append(c);
                hasContent = true;
            }
        }
        if (hasContent) {
            args.add(currentArg.toString());
        }
        return args;
    }

    private static String getPathFromEnv(String targetCmd) {
        if (targetCmd.contains("/") || targetCmd.contains(File.separator)) {
            File f = new File(targetCmd);
            if (!f.isAbsolute()) {
                f = new File(currentDir, targetCmd);
            }
            if (f.exists() && f.isFile() && f.canExecute()) {
                try {
                    return f.getCanonicalPath();
                } catch (IOException e) {
                    return f.getAbsolutePath();
                }
            }
            return null;
        }

        String pathEnv = System.getenv("PATH");
        if (pathEnv == null || pathEnv.isEmpty()) return null;

        for (String dir : pathEnv.split(File.pathSeparator)) {
            File file = new File(dir, targetCmd);
            if (file.exists() && file.isFile() && file.canExecute()) {
                return file.getAbsolutePath();
            }
        }
        return null;
    }

    private static Process executeExternalProgram(String[] cmdArgs, String stdoutFile, boolean appendStdout, String stderrFile, boolean appendStderr, boolean isBackground) {
        try {
            ProcessBuilder pb = new ProcessBuilder(cmdArgs);
            pb.directory(new File(currentDir));
            
            if (stdoutFile != null) {
                File file = new File(stdoutFile);
                if (file.getParentFile() != null) file.getParentFile().mkdirs();
                pb.redirectOutput(appendStdout ? ProcessBuilder.Redirect.appendTo(file) : ProcessBuilder.Redirect.to(file));
            } else {
                pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
            }

            if (stderrFile != null) {
                File file = new File(stderrFile);
                if (file.getParentFile() != null) file.getParentFile().mkdirs();
                pb.redirectError(appendStderr ? ProcessBuilder.Redirect.appendTo(file) : ProcessBuilder.Redirect.to(file));
            } else {
                pb.redirectError(ProcessBuilder.Redirect.INHERIT);
            }

            pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
            Process p = pb.start();
            if (!isBackground) {
                p.waitFor();
            }
            return p;
        } catch (Exception e) {
            System.err.println("Error executing command: " + e.getMessage());
            return null;
        }
    }
}
