import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {
    private static String currentDir = System.getProperty("user.dir");

    public static void main(String[] args) throws Exception {
        Scanner sc = new Scanner(System.in);

        while (true) {
            System.out.print("$ ");
            System.out.flush();
            
            if (!sc.hasNextLine()) {
                break;
            }
            
            String input = sc.nextLine();
            if (input == null) break;
            // Note: Don't trim the whole line, as spaces might be escaped or part of a command
            // But for this challenge, input.trim() is mostly fine.
            input = input.trim();
            if (input.isEmpty()) {
                continue;
            }

            List<String> argsList = parseCommandLine(input);
            if (argsList.isEmpty()) {
                continue;
            }

            // Redirection state
            String stdoutFile = null;
            boolean appendStdout = false;
            String stderrFile = null;
            boolean appendStderr = false;
            List<String> commandArgs = new ArrayList<>();

            // Parse redirections from the arguments list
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
            
            // Save original streams to restore later
            PrintStream originalOut = System.out;
            PrintStream originalErr = System.err;
            PrintStream redirectedOut = null;
            PrintStream redirectedErr = null;

            try {
                if (stdoutFile != null) {
                    redirectedOut = new PrintStream(new FileOutputStream(stdoutFile, appendStdout));
                    System.setOut(redirectedOut);
                }
                if (stderrFile != null) {
                    redirectedErr = new PrintStream(new FileOutputStream(stderrFile, appendStderr));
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
                    if (targetPath == null || targetPath.isEmpty()) {
                        // If HOME is not set and no arg, do nothing or go to root
                        continue;
                    }
                    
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
                        // Standard shell prints error to stderr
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
                else {
                    String fullPath = getPathFromEnv(command);
                    if (fullPath != null) {
                        // External programs handle their own redirection via ProcessBuilder
                        executeExternalProgram(commandArgs.toArray(new String[0]), stdoutFile, appendStdout, stderrFile, appendStderr);
                    } else {
                        System.out.println(command + ": command not found");
                    }
                }
            } finally {
                // Restore streams and close redirected ones
                if (redirectedOut != null) redirectedOut.close();
                if (redirectedErr != null) redirectedErr.close();
                System.setOut(originalOut);
                System.setErr(originalErr);
            }
        }
        sc.close();
    }

    private static boolean isBuiltin(String cmd) {
        return cmd.equals("echo") || cmd.equals("type") || cmd.equals("exit") || cmd.equals("pwd") || cmd.equals("cd");
    }

    private static List<String> parseCommandLine(String input) {
        List<String> args = new ArrayList<>();
        StringBuilder currentArg = new StringBuilder();
        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;
        boolean hasContent = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            // Unquoted backslash
            if (c == '\\' && !inSingleQuotes && !inDoubleQuotes) {
                if (i + 1 < input.length()) {
                    currentArg.append(input.charAt(++i));
                    hasContent = true;
                }
            } 
            // Single quotes
            else if (c == '\'' && !inDoubleQuotes) {
                inSingleQuotes = !inSingleQuotes;
                hasContent = true;
            } 
            // Double quotes
            else if (c == '"' && !inSingleQuotes) {
                inDoubleQuotes = !inDoubleQuotes;
                hasContent = true;
            } 
            // Content inside single quotes
            else if (inSingleQuotes) {
                currentArg.append(c);
                hasContent = true;
            } 
            // Content inside double quotes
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
            // Whitespace separates tokens
            else if (Character.isWhitespace(c)) {
                if (hasContent) {
                    args.add(currentArg.toString());
                    currentArg.setLength(0);
                    hasContent = false;
                }
            } 
            // Special characters like redirection (when not quoted)
            else if (c == '>') {
                if (hasContent) {
                    args.add(currentArg.toString());
                    currentArg.setLength(0);
                    hasContent = false;
                }
                // Check if it's >>
                if (i + 1 < input.length() && input.charAt(i + 1) == '>') {
                    args.add(">>");
                    i++;
                } else {
                    args.add(">");
                }
            } 
            else if (c == '1' || c == '2') {
                // Peek if it's 1> or 2>
                if (i + 1 < input.length() && input.charAt(i + 1) == '>') {
                    if (hasContent) {
                        args.add(currentArg.toString());
                        currentArg.setLength(0);
                        hasContent = false;
                    }
                    String op = c + ">";
                    i++;
                    if (i + 1 < input.length() && input.charAt(i + 1) == '>') {
                        op += ">";
                        i++;
                    }
                    args.add(op);
                } else {
                    currentArg.append(c);
                    hasContent = true;
                }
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
        // Handle absolute and relative paths
        if (targetCmd.contains("/") || targetCmd.contains(File.separator)) {
            File f = new File(targetCmd);
            if (f.exists() && f.isFile() && f.canExecute()) {
                return f.getAbsolutePath();
            }
            // For relative paths, we should also check relative to currentDir
            File relFile = new File(currentDir, targetCmd);
            if (relFile.exists() && relFile.isFile() && relFile.canExecute()) {
                return relFile.getAbsolutePath();
            }
            return null;
        }

        String pathEnv = System.getenv("PATH");
        if (pathEnv == null || pathEnv.isEmpty()) {
            return null;
        }

        String[] directories = pathEnv.split(File.pathSeparator);
        for (String dir : directories) {
            File file = new File(dir, targetCmd);
            if (file.exists() && file.isFile() && file.canExecute()) {
                return file.getAbsolutePath();
            }
        }
        return null;
    }

    private static void executeExternalProgram(String[] cmdArgs, String stdoutFile, boolean appendStdout, String stderrFile, boolean appendStderr) {
        try {
            ProcessBuilder pb = new ProcessBuilder(cmdArgs);
            pb.directory(new File(currentDir));
            
            // Handle output redirection
            if (stdoutFile != null) {
                if (appendStdout) {
                    pb.redirectOutput(ProcessBuilder.Redirect.appendTo(new File(stdoutFile)));
                } else {
                    pb.redirectOutput(ProcessBuilder.Redirect.to(new File(stdoutFile)));
                }
            } else {
                pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
            }

            // Handle error redirection
            if (stderrFile != null) {
                if (appendStderr) {
                    pb.redirectError(ProcessBuilder.Redirect.appendTo(new File(stderrFile)));
                } else {
                    pb.redirectError(ProcessBuilder.Redirect.to(new File(stderrFile)));
                }
            } else {
                pb.redirectError(ProcessBuilder.Redirect.INHERIT);
            }

            pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
            
            Process process = pb.start();
            process.waitFor();
        } catch (Exception e) {
            // We should use originalErr if possible, but System.err is fine here
            System.err.println("Error executing command: " + e.getMessage());
        }
    }
}
