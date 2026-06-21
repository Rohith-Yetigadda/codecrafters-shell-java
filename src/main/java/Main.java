import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Scanner;
import java.util.Set;

public class Main {
    static final Set<String> BUILTINS = Set.of("echo", "exit", "type", "pwd", "cd");

    static String currentDir = System.getProperty("user.dir");

    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);

        while (true) {
            System.out.print("$ ");
            String input = scanner.nextLine();

            if (input.equals("exit") || input.startsWith("exit ")) {
                break;

            } else if (input.startsWith("echo ")) {
                System.out.println(input.substring(5));

            } else if (input.equals("pwd")) {
                System.out.println(currentDir);

            } else if (input.startsWith("cd ")) {
                String path = input.substring(3).trim();

                Path resolved;

                if (path.equals("~")) {
                    resolved = Paths.get(System.getenv("HOME"));
                } else {
                    Path target = Paths.get(path);

                    if (target.isAbsolute()) {
                        resolved = target.normalize();
                    } else {
                        resolved = Paths.get(currentDir).resolve(target).normalize();
                    }
                }

                if (Files.isDirectory(resolved)) {
                    currentDir = resolved.toString();
                } else {
                    System.out.println("cd: " + path + ": No such file or directory");
                }

            } else if (input.startsWith("type ")) {
                String name = input.substring(5).trim();

                if (BUILTINS.contains(name)) {
                    System.out.println(name + " is a shell builtin");
                } else {
                    String path = findInPath(name);

                    if (path != null) {
                        System.out.println(name + " is " + path);
                    } else {
                        System.out.println(name + ": not found");
                    }
                }

            } else {
                String[] parts = input.split(" ");

                if (findInPath(parts[0]) != null) {
                    try {
                        Process process =
                                new ProcessBuilder(parts)
                                        .directory(new File(currentDir))
                                        .inheritIO()
                                        .start();

                        process.waitFor();
                    } catch (Exception e) {
                    }
                } else {
                    System.out.println(input + ": command not found");
                }
            }
        }

        scanner.close();
    }

    static String findInPath(String command) {
        String pathEnv = System.getenv("PATH");

        if (pathEnv == null) {
            return null;
        }

        for (String dir : pathEnv.split(File.pathSeparator)) {
            File file = new File(dir, command);

            if (file.exists() && file.canExecute()) {
                return file.getAbsolutePath();
            }
        }

        return null;
    }
}