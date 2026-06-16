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

            // Parse the input into arguments using our custom tokenization logic
            List<String> argsList = parseCommandLine(input);
            if (argsList.isEmpty()) {
                continue;
            }

            String command = argsList.get(0);

            if (command.equals("exit")) {
                break;
            } 
            else if (command.equals("echo")) {
                // For echo, print all parsed arguments joined by a single space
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
                    // Convert back to string array for ProcessBuilder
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
     * space collapsing, and adjacent string concatenation.
     */
    private static List<String> parseCommandLine(String input) {
        List<String> args = new ArrayList<>();
        StringBuilder currentArg = new StringBuilder();
        boolean inSingleQuotes = false;
        boolean hasContent = false; // Tracks if we started building an argument segment

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            if (c == '\'') {
                // Toggle quote state
                inSingleQuotes = !inSingleQuotes;
                hasContent = true; // Quotes present count as an active argument part (even empty ones like '')
            } 
            else if (inSingleQuotes) {
                // If inside single quotes, literally add EVERYTHING (including whitespace)
                currentArg.append(c);
                hasContent = true;
            } 
            else if (Character.isWhitespace(c)) {
                // Outside quotes, a space triggers the completion of the current argument
                if (hasContent) {
                    args.add(currentArg.toString());
                    currentArg.setLength(0);
                    hasContent = false;
                }
            } 
            else {
                // Standard character outside quotes
                currentArg.append(c);
                hasContent = true;
            }
        }

        // Add the trailing argument if one is left over at the end of the line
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
