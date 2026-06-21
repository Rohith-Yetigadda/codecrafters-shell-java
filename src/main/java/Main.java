import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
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

            String[] parts = parseCommand(input);

            if (parts.length == 0) {
                continue;
            }

            if (parts[0].equals("exit")) {
                break;
            } else if (parts[0].equals("echo")) {
                StringBuilder out = new StringBuilder();

                for (int i = 1; i < parts.length; i++) {
                    if (i > 1) {
                        out.append(" ");
                    }
                    out.append(parts[i]);
                }

                System.out.println(out);
            } else if (parts[0].equals("pwd")) {
                System.out.println(currentDir);
            } else if (parts[0].equals("cd")) {
                if (parts.length < 2) {
                    continue;
                }

                String path = parts[1];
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
            } else if (parts[0].equals("type")) {
                if (parts.length < 2) {
                    continue;
                }

                String name = parts[1];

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
                String executablePath = findInPath(parts[0]);

                if (executablePath != null) {
                    try {
                        String[] command = parts.clone();
                        command[0] = executablePath;

                        Process process = new ProcessBuilder(command)
                                .directory(new File(currentDir))
                                .inheritIO()
                                .start();

                        process.waitFor();
                    } catch (Exception e) {
                    }
                } else {
                    System.out.println(parts[0] + ": command not found");
                }
            }
        }

        scanner.close();
    }

    static String[] parseCommand(String input) {
        List<String> args = new ArrayList<>();
        StringBuilder current = new StringBuilder();

        boolean inSingleQuote = false;
        boolean inDoubleQuote = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            if (inSingleQuote) {
                if (c == '\'') {
                    inSingleQuote = false;
                } else {
                    current.append(c);
                }
            } else if (inDoubleQuote) {
                if (c == '"') {
                    inDoubleQuote = false;
                } else if (c == '\\' && i + 1 < input.length()) {
                    char next = input.charAt(i + 1);

                    if (next == '"' || next == '\\') {
                        current.append(next);
                        i++;
                    } else {
                        current.append('\\');
                        current.append(next);
                        i++;
                    }
                } else {
                    current.append(c);
                }
            } else {
                if (c == '\\' && i + 1 < input.length()) {
                    current.append(input.charAt(i + 1));
                    i++;
                } else if (c == '\'') {
                    inSingleQuote = true;
                } else if (c == '"') {
                    inDoubleQuote = true;
                } else if (Character.isWhitespace(c)) {
                    if (current.length() > 0) {
                        args.add(current.toString());
                        current.setLength(0);
                    }
                } else {
                    current.append(c);
                }
            }
        }

        if (current.length() > 0) {
            args.add(current.toString());
        }

        return args.toArray(new String[0]);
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