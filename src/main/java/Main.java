import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);
        String currentDir = System.getProperty("user.dir");

        while (true) {
            System.out.print("$ ");

            if (!scanner.hasNextLine()) {
                break;
            }

            String input = scanner.nextLine();

            if (input.trim().isEmpty()) {
                continue;
            }

            if (input.equals("exit 0")) {
                System.exit(0);
            }

            String redirectTarget = null;
            boolean append = false;
            boolean isStderr = false;
            boolean hasRedirection = false;

            String[] operators = {"1>>", "2>>", ">>", "1>", "2>", ">"};

            int redirectPos = -1;
            String foundOperator = null;

            for (String op : operators) {
                int idx = input.lastIndexOf(op);

                if (idx != -1) {
                    redirectPos = idx;
                    foundOperator = op;
                    break;
                }
            }

            String commandPart = input;

            if (redirectPos != -1) {
                hasRedirection = true;

                redirectTarget =
                        input.substring(redirectPos + foundOperator.length()).trim();

                commandPart = input.substring(0, redirectPos).trim();

                append = foundOperator.contains(">>");
                isStderr = foundOperator.startsWith("2");
            }

            List<String> commandArgs = parseCommand(commandPart);

            if (commandArgs.isEmpty()) {
                continue;
            }

            String command = commandArgs.get(0);

            PrintStream outStream = System.out;
            PrintStream errStream = System.err;
            FileOutputStream fos = null;

            if (hasRedirection) {
                File file = new File(redirectTarget);

                if (file.getParentFile() != null) {
                    file.getParentFile().mkdirs();
                }

                fos = new FileOutputStream(file, append);

                if (isStderr) {
                    errStream = new PrintStream(fos);
                } else {
                    outStream = new PrintStream(fos);
                }
            }

            if (command.equals("cd")) {

                if (commandArgs.size() < 2) {
                    continue;
                }

                String path = commandArgs.get(1);

                File dir;

                if (path.equals("~")) {
                    dir = new File(System.getenv("HOME"));
                } else {
                    File target = new File(path);

                    if (target.isAbsolute()) {
                        dir = target;
                    } else {
                        dir = new File(currentDir, path);
                    }
                }

                if (dir.exists() && dir.isDirectory()) {
                    currentDir = dir.getCanonicalPath();
                } else {
                    System.out.println("cd: " + path + ": No such file or directory");
                }

            } else if (command.equals("pwd")) {

                outStream.println(currentDir);

            } else if (command.equals("echo")) {

                StringBuilder sb = new StringBuilder();

                for (int i = 1; i < commandArgs.size(); i++) {
                    if (i > 1) {
                        sb.append(" ");
                    }

                    sb.append(commandArgs.get(i));
                }

                outStream.println(sb);

            } else {

                try {
                    ProcessBuilder pb = new ProcessBuilder(commandArgs);
                    pb.directory(new File(currentDir));

                    if (hasRedirection) {
                        File file = new File(redirectTarget);

                        if (isStderr) {

                            if (append) {
                                pb.redirectError(ProcessBuilder.Redirect.appendTo(file));
                            } else {
                                pb.redirectError(file);
                            }

                            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);

                        } else {

                            if (append) {
                                pb.redirectOutput(ProcessBuilder.Redirect.appendTo(file));
                            } else {
                                pb.redirectOutput(file);
                            }

                            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                        }

                    } else {
                        pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                    }

                    Process process = pb.start();
                    process.waitFor();

                } catch (IOException e) {
                    errStream.println(command + ": command not found");
                }
            }

            if (fos != null) {
                fos.close();
            }
        }

        scanner.close();
    }

    private static List<String> parseCommand(String input) {
        List<String> args = new ArrayList<>();
        StringBuilder current = new StringBuilder();

        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;
        boolean escapeNext = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            if (escapeNext) {
                current.append(c);
                escapeNext = false;
                continue;
            }

            if (c == '\\' && !inSingleQuotes) {

                if (inDoubleQuotes && i + 1 < input.length()) {

                    char next = input.charAt(i + 1);

                    if (next == '\\' || next == '"' || next == '$' || next == '`') {
                        escapeNext = true;
                        continue;
                    }

                } else if (!inDoubleQuotes) {
                    escapeNext = true;
                    continue;
                }
            }

            if (c == '\'' && !inDoubleQuotes) {
                inSingleQuotes = !inSingleQuotes;
                continue;
            }

            if (c == '"' && !inSingleQuotes) {
                inDoubleQuotes = !inDoubleQuotes;
                continue;
            }

            if (Character.isWhitespace(c)
                    && !inSingleQuotes
                    && !inDoubleQuotes) {

                if (current.length() > 0) {
                    args.add(current.toString());
                    current.setLength(0);
                }

                continue;
            }

            current.append(c);
        }

        if (current.length() > 0) {
            args.add(current.toString());
        }

        return args;
    }
}