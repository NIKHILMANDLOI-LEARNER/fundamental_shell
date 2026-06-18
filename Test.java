
import java.io.*;
import java.util.*;

public class Test {
    public static void main(String[] args) throws Exception {
        // Create a script that prints its argv[0]
        File script = new File("print_argv0.sh");
        PrintWriter out = new PrintWriter(script);
        out.println("#!/bin/sh");
        out.println("echo \"Arg 0: $0\"");
        out.close();
        script.setExecutable(true);

        // Add current directory to PATH
        String currentDir = System.getProperty("user.dir");
        
        System.out.println("Running with absolute path:");
        run(currentDir + "/print_argv0.sh");

        System.out.println("\nRunning with name (if in PATH):");
        // We can't easily modify PATH for this process, but we can for the child
        run("./print_argv0.sh");
    }

    static void run(String cmd) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.inheritIO();
        pb.start().waitFor();
    }
}
