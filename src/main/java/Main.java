import java.io.File;
import java.util.Scanner;
import java.util.ArrayList;
import java.util.List;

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

            // Split the input line by spaces to separate the command from its arguments
            String[] inputParts = input.split("\\s+");
            String command = inputParts[0];

            if (command.equals("exit")) {
                break;
            } 
            else if (command.equals("echo")) {
                // Reconstruct the echo string manually to keep original spacing or use a simple join
                System.out.println(input.substring(5).trim());
            } 
            else if (command.equals("type")) {
                if (inputParts.length < 2) {
                    System.out.println("type: missing operand");
                    continue;
                }
                String targetCmd = inputParts[1];

                // Check if it's a shell builtin
                if (targetCmd.equals("echo") || targetCmd.equals("type") || targetCmd.equals("exit")) {
                    System.out.println(targetCmd + " is a shell builtin");
                } 
                // Search system PATH
                else {
                    String fullPath = getPathFromEnv(targetCmd);
                    if (fullPath != null) {
                        System.out.println(targetCmd + " is " + fullPath);
                    } else {
                        System.out.println(targetCmd + ": not found");
                    }
                }
            } 
            // If it's not a builtin, check if it's an external executable program
            else {
                String fullPath = getPathFromEnv(command);
                
                if (fullPath != null) {
                    // Execute the external program with arguments
                    executeExternalProgram(inputParts);
                } else {
                    System.out.println(command + ": command not found");
                }
            }
        }
        sc.close();
    }

    /**
     * Searches for the given command in the system's PATH directories.
     */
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

    /**
     * Spawns a new OS process to run the external command with its given arguments.
     */
    private static void executeExternalProgram(String[] inputParts) {
        try {
            // ProcessBuilder takes the command name and arguments as an array/list
            ProcessBuilder pb = new ProcessBuilder(inputParts);
            
            // Redirect the external program's output stream directly to your shell's console
            pb.inheritIO();
            
            // Start the program execution
            Process process = pb.start();
            
            // Wait for the program to finish running before prompting the user for the next input
            process.waitFor();
            
        } catch (Exception e) {
            System.out.println("Error executing command: " + e.getMessage());
        }
    }
}
