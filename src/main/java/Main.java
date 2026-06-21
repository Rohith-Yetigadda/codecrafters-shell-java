import java.io.File;
import java.lang.ProcessBuilder.Redirect;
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

            String[] parsed = parseCommand(input);

            if (parsed.length == 0) {
                continue;
            }

            String stdoutFile = null;
            String stderrFile = null;
            List<String> commandParts = new ArrayList<>();

            for (int i = 0; i < parsed.length; i++) {
                if ((parsed[i].equals(">") || parsed[i].equals("1>")) && i + 1 < parsed.length) {
                    stdoutFile = parsed[i + 1];
                    i++;
                } else if (parsed[i].equals("2>") && i + 1 < parsed.length) {
                    stderrFile = parsed[i + 1];
                    i++;
                } else {
                    commandParts.add(parsed[i]);
                }
            }

            String[] parts = commandParts.toArray(new String[0]);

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

                String output = out.toString() + System.lineSeparator();

                if (stdoutFile != null) {
                    Files.writeString(Path.of(stdoutFile), output);
                } else {
                    System.out.print(output);
                }

                if (stderrFile != null) {
                    Files.writeString(Path.of(stderrFile), "");
                }

            } else if (parts[0].equals("pwd")) {
                String output = currentDir + System.lineSeparator();

                if (stdoutFile != null) {
                    Files.writeString(Path.of(stdoutFile), output);
                } else {
                    System.out.print(output);
                }

                if (stderrFile != null) {
                    Files.writeString(Path.of(stderrFile), "");
                }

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
                    String error = "cd: " + path + ": No such file or directory" + System.lineSeparator();

                    if (stderrFile != null) {
                        Files.writeString(Path.of(stderrFile), error);
                    } else {
                        System.err.print(error);
                    }
                }

            } else if (parts[0].equals("type")) {
                if (parts.length < 2) {
                    continue;
                }

                String result;

                if (BUILTINS.contains(parts[1])) {
                    result = parts[1] + " is a shell builtin";
                } else {
                    String path = findInPath(parts[1]);

                    if (path != null) {
                        result = parts[1] + " is " + path;
                    } else {
                        result = parts[1] + ": not found";
                    }
                }

                result += System.lineSeparator();

                if (stdoutFile != null) {
                    Files.writeString(Path.of(stdoutFile), result);
                } else {
                    System.out.print(result);
                }

                if (stderrFile != null) {
                    Files.writeString(Path.of(stderrFile), "");
                }

            } else {
                String executablePath = findInPath(parts[0]);

                if (executablePath != null) {
                    try {
                        ProcessBuilder pb = new ProcessBuilder(parts);
                        pb.directory(new File(currentDir));

                        if (stdoutFile != null) {
                            pb.redirectOutput(new File(stdoutFile));
                        } else {
                            pb.redirectOutput(Redirect.INHERIT);
                        }

                        if (stderrFile != null) {
                            pb.redirectError(new File(stderrFile));
                        } else {
                            pb.redirectError(Redirect.INHERIT);
                        }

                        Process process = pb.start();
                        process.waitFor();
                    } catch (Exception e) {
                    }
                } else {
                    String error = parts[0] + ": command not found" + System.lineSeparator();

                    if (stderrFile != null) {
                        Files.writeString(Path.of(stderrFile), error);
                    } else {
                        System.err.print(error);
                    }

                    if (stdoutFile != null) {
                        Files.writeString(Path.of(stdoutFile), "");
                    }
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