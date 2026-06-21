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
        int jobId = 1; // Track background job numbers

        while (true) {
            System.out.print("$ ");

            if (!scanner.hasNextLine()) {
                break;
            }

            String input = scanner.nextLine();

            if (input.trim().isEmpty()) {
                continue;
            }

            List<String> parsedInput = parseCommand(input);

            if (parsedInput.isEmpty()) {
                continue;
            }

            // 1. Detect and strip '&' from the end of the command
            boolean isBackground = false;
            if (parsedInput.get(parsedInput.size() - 1).equals("&")) {
                isBackground = true;
                parsedInput.remove(parsedInput.size() - 1);
            }

            // If the input was just "&", skip
            if (parsedInput.isEmpty()) {
                continue;
            }

            if (parsedInput.get(0).equals("exit")) {
                int status = 0;
                if (parsedInput.size() >= 2) {
                    try {
                        status = Integer.parseInt(parsedInput.get(1));
                    } catch (NumberFormatException e) {
                        status = 0;
                    }
                }
                System.exit(status);
            }

            String redirectTarget = null;
            boolean append = false;
            boolean isStderr = false;

            int redirectIndex = -1;
            String operator = null;

            for (int i = 0; i < parsedInput.size(); i++) {
                String token = parsedInput.get(i);

                if (token.equals(">") || token.equals("1>")
                        || token.equals(">>") || token.equals("1>>")
                        || token.equals("2>") || token.equals("2>>")) {
                    redirectIndex = i;
                    operator = token;
                    break;
                }
            }

            List<String> commandArgs;

            if (redirectIndex != -1) {
                commandArgs = new ArrayList<>(parsedInput.subList(0, redirectIndex));

                if (redirectIndex + 1 < parsedInput.size()) {
                    redirectTarget = parsedInput.get(redirectIndex + 1);
                }

                append = operator.contains(">>");
                isStderr = operator.startsWith("2");
            } else {
                commandArgs = parsedInput;
            }

            if (commandArgs.isEmpty()) {
                continue;
            }

            String command = commandArgs.get(0);

            PrintStream outStream = System.out;
            PrintStream errStream = System.err;
            FileOutputStream fos = null;

            if (redirectTarget != null) {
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
                    if (fos != null) fos.close();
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
                    errStream.println("cd: " + path + ": No such file or directory");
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

            } else if (command.equals("type")) {

                if (commandArgs.size() < 2) {
                    if (fos != null) fos.close();
                    continue;
                }

                String target = commandArgs.get(1);

                if (target.equals("echo")
                        || target.equals("exit")
                        || target.equals("type")
                        || target.equals("pwd")
                        || target.equals("cd")
                        || target.equals("jobs")) {

                    outStream.println(target + " is a shell builtin");

                } else {

                    String pathEnv = System.getenv("PATH");
                    boolean found = false;

                    if (pathEnv != null) {
                        String[] paths = pathEnv.split(File.pathSeparator);

                        for (String path : paths) {
                            File file = new File(path, target);

                            if (file.exists() && file.isFile() && file.canExecute()) {
                                outStream.println(target + " is " + file.getAbsolutePath());
                                found = true;
                                break;
                            }
                        }
                    }

                    if (!found) {
                        outStream.println(target + ": not found");
                    }
                }

            } else if (command.equals("jobs")) {
                // Do nothing: Empty output expected
            } else {

                try {
                    ProcessBuilder pb = new ProcessBuilder(commandArgs);
                    pb.directory(new File(currentDir));

                    if (redirectTarget != null) {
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

                    // 2. Do not wait if it's a background process
                    if (isBackground) {
                        System.out.printf("[%d] %d%n", jobId++, process.pid());
                    } else {
                        process.waitFor();
                    }

                } catch (IOException e) {
                    errStream.println(command + ": command not found");
                }
            }

            if (outStream != System.out) outStream.flush();
            if (errStream != System.err) errStream.flush();

            if (fos != null) {
                fos.close();
            }
        }

        scanner.close();
    }

    private static List<String> parseCommand(String input) {
        List<String> args = new ArrayList<>();
        StringBuilder token = new StringBuilder();

        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;
        boolean escapeNext = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            if (escapeNext) {
                token.append(c);
                escapeNext = false;
                continue;
            }

            if (c == '\\' && !inSingleQuotes) {
                if (inDoubleQuotes) {
                    if (i + 1 < input.length()) {
                        char next = input.charAt(i + 1);
                        if (next == '\\' || next == '"' || next == '$' || next == '`') {
                            escapeNext = true;
                            continue;
                        }
                    }
                    token.append(c);
                    continue;
                } else {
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

            if (!inSingleQuotes && !inDoubleQuotes) {
                if (Character.isWhitespace(c)) {
                    if (token.length() > 0) {
                        args.add(token.toString());
                        token.setLength(0);
                    }
                    continue;
                }

                // 3. Added '&' here so the parser can safely break it out
                //    even if the user typed "sleep 500&" with no space.
                if (c == '<' || c == '&') {
                    if (token.length() > 0) {
                        args.add(token.toString());
                        token.setLength(0);
                    }
                    args.add(String.valueOf(c));
                    continue;
                }

                if ((c == '1' || c == '2') && i + 1 < input.length() && input.charAt(i + 1) == '>') {
                    if (token.length() > 0) {
                        args.add(token.toString());
                        token.setLength(0);
                    }
                    if (i + 2 < input.length() && input.charAt(i + 2) == '>') {
                        args.add("" + c + ">>");
                        i += 2;
                    } else {
                        args.add("" + c + ">");
                        i += 1;
                    }
                    continue;
                }

                if (c == '>') {
                    if (token.length() > 0) {
                        args.add(token.toString());
                        token.setLength(0);
                    }
                    if (i + 1 < input.length() && input.charAt(i + 1) == '>') {
                        args.add(">>");
                        i++;
                    } else {
                        args.add(">");
                    }
                    continue;
                }
            }

            token.append(c);
        }

        if (token.length() > 0) {
            args.add(token.toString());
        }

        return args;
    }
}