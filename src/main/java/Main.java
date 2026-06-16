import java.io.File;
import java.util.Scanner;

public class Main {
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
            // New pwd Builtin Implementation
            else if (command.equals("pwd")) {
                // System.getProperty("user.dir") fetches the absolute path of the current directory
                String currentWorkingDirectory = System.getProperty("user.dir");
                System.out.println(currentWorkingDirectory);
            }
            else if (command.equals("type")) {
                if (inputParts.length < 2) {
                    System.out.println("type: missing operand");
                    continue;
                }
                String targetCmd = inputParts[1];

                // Added "pwd" to the builtin checks
                if (targetCmd.equals("echo") || targetCmd.equals("type") || targetCmd.equals("exit") || targetCmd.equals("pwd")) {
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
            Process process = pb.start();
            process.waitFor();
        } catch (Exception e) {
            System.out.println("Error executing command: " + e.getMessage());
        }
    }
}
