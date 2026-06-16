import java.io.File;
import java.util.Scanner;

public class Main {
    // Track the current working directory globally within the program execution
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

            String[] inputParts = input.split("\\s+");
            String command = inputParts[0];

            if (command.equals("exit")) {
                break;
            } 
            else if (command.equals("echo")) {
                System.out.println(input.substring(5).trim());
            } 
            else if (command.equals("pwd")) {
                System.out.println(currentDir);
            }
            // Updated cd Builtin Implementation (Absolute, Relative, and ~)
            else if (command.equals("cd")) {
                if (inputParts.length < 2) {
                    continue; 
                }
                
                String targetPath = inputParts[1];
                File directory;

                // 1. Handle Home Directory Shortcut (~)
                if (targetPath.equals("~")) {
                    String homeDir = System.getenv("HOME");
                    if (homeDir == null || homeDir.isEmpty()) {
                        System.out.println("cd: HOME not set");
                        continue;
                    }
                    directory = new File(homeDir);
                } 
                // 2. Handle Absolute Paths
                else if (targetPath.startsWith("/")) {
                    directory = new File(targetPath);
                } 
                // 3. Handle Relative Paths
                else {
                    directory = new File(currentDir, targetPath);
                }

                // Verify if the resolved path exists and is a valid directory folder
                if (directory.exists() && directory.isDirectory()) {
                    currentDir = directory.getCanonicalPath();
                } else {
                    System.out.println("cd: " + targetPath + ": No such file or directory");
                }
            }
            else if (command.equals("type")) {
                if (inputParts.length < 2) {
                    System.out.println("type: missing operand");
                    continue;
                }
                String targetCmd = inputParts[1];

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
                    executeExternalProgram(inputParts);
                } else {
                    System.out.println(command + ": command not found");
                }
            }
        }
        sc.close();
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
