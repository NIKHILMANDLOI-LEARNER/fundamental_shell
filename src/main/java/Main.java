import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {
    private static String currentDir = System.getProperty("user.dir");

    public static void main(String[] args) throws Exception {
        Scanner sc = new Scanner(System.in);

        while (true) {
            System.out.print("$ ");
            
            if (!sc.hasNextLine()) {
                break;
            }
            
            String input = sc.nextLine().trim();
            if (input.isEmpty()) {
                continue;
            }

            List<String> argsList = parseCommandLine(input);
            if (argsList.isEmpty()) {
                continue;
            }

            String command = argsList.get(0);

            if (command.equals("exit")) {
                break;
            } 
            else if (command.equals("echo")) {
                for (int i = 1; i < argsList.size(); i++) {
                    System.out.print(argsList.get(i));
                    if (i < argsList.size() - 1) {
                        System.out.print(" ");
                    }
                }
                System.out.println();
            } 
            else if (command.equals("pwd")) {
                System.out.println(currentDir);
            }
            else if (command.equals("cd")) {
                if (argsList.size() < 2) {
                    continue; 
                }
                
                String targetPath = argsList.get(1);
                File directory;

                if (targetPath.equals("~")) {
                    String homeDir = System.getenv("HOME");
                    if (homeDir == null || homeDir.isEmpty()) {
                        System.out.println("cd: HOME not set");
                        continue;
                    }
                    directory = new File(homeDir);
                } 
                else if (targetPath.startsWith("/")) {
                    directory = new File(targetPath);
                } 
                else {
                    directory = new File(currentDir, targetPath);
                }

                if (directory.exists() && directory.isDirectory()) {
                    currentDir = directory.getCanonicalPath();
                } else {
                    System.out.println("cd: " + targetPath + ": No such file or directory");
                }
            }
            else if (command.equals("type")) {
                if (argsList.size() < 2) {
                    System.out.println("type: missing operand");
                    continue;
                }
                String targetCmd = argsList.get(1);

                if (targetCmd.equals("echo") || targetCmd.equals("type") || targetCmd.equals("exit") || targetCmd.equals("pwd") || targetCmd.equals("cd")) {
                    System.out.println(targetCmd + " is a shell builtin");
                } 
                else {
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
                    executeExternalProgram(argsList.toArray(new String[0]));
                } else {
                    System.out.println(command + ": command not found");
                }
            }
        }
        sc.close();
    }

    /**
     * Parses a command line string character by character, handling single quotes,
     * double quotes, unquoted backslashes, space collapsing, and implicit concatenation.
     */
    private static List<String> parseCommandLine(String input) {
        List<String> args = new ArrayList<>();
        StringBuilder currentArg = new StringBuilder();
        
        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;
        boolean hasContent = false; 

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            // Handle unquoted backslash escaping
            if (c == '\\' && !inSingleQuotes && !inDoubleQuotes) {
                // If there's a character following the backslash, grab it literally
                if (i + 1 < input.length()) {
                    i++; // Skip ahead to the next character
                    currentArg.append(input.charAt(i));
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
            else if (inSingleQuotes || inDoubleQuotes) {
                currentArg.append(c);
                hasContent = true;
            } 
            else if (Character.isWhitespace(c)) {
                if (hasContent) {
                    args.add(currentArg.toString());
                    currentArg.setLength(0);
                    hasContent = false;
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

    private static void executeExternalProgram(String[] inputParts) {
        try {
            ProcessBuilder pb = new ProcessBuilder(inputParts);
            pb.inheritIO();
            pb.directory(new File(currentDir));
            Process process = pb.start();
            process.waitFor();
        } catch (Exception e) {
            System.out.println("Error executing command: " + e.getMessage());
        }
    }
}
