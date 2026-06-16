import java.io.File;
import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {
        // Move Scanner outside the loop to avoid creating a new instance every iteration
        Scanner sc = new Scanner(System.in);

        while (true) {
            System.out.print("$ ");
            
            // Handle cases where input might be empty/null
            if (!sc.hasNextLine()) {
                break;
            }
            
            String command = sc.nextLine().trim();

            if (command.equals("exit")) {
                break;
            } 
            else if (command.startsWith("echo ")) {
                System.out.println(command.substring(5));
            } 
            else if (command.startsWith("type ")) {
                String targetCmd = command.substring(5).trim();

                // 1. Check if it's a shell builtin
                if (targetCmd.equals("echo") || targetCmd.equals("type") || targetCmd.equals("exit")) {
                    System.out.println(targetCmd + " is a shell builtin");
                } 
                // 2. If not a builtin, search the system PATH
                else {
                    String fullPath = getPathFromEnv(targetCmd);
                    if (fullPath != null) {
                        System.out.println(targetCmd + " is " + fullPath);
                    } else {
                        System.out.println(targetCmd + ": not found");
                    }
                }
            } 
            else if (!command.isEmpty()) {
                System.out.println(command + ": command not found");
            }
        }
        sc.close();
    }

    /**
     * Searches for the given command in the system's PATH directories.
     * Returns the absolute path if found and executable, otherwise returns null.
     */
    private static String getPathFromEnv(String targetCmd) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null || pathEnv.isEmpty()) {
            return null;
        }

        // Use File.pathSeparator to handle ':' on Linux/macOS and ';' on Windows automatically
        String[] directories = pathEnv.split(File.pathSeparator);

        for (String dir : directories) {
            File file = new File(dir, targetCmd);
            
            // Check if file exists, is a normal file (not a directory), and is executable
            if (file.exists() && file.isFile() && file.canExecute()) {
                return file.getAbsolutePath();
            }
        }

        return null;
    }
}
