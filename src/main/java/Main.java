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
        while (true) {
            System.out.print("$ ");
            if (!scanner.hasNextLine()) break;
            String input = scanner.nextLine().trim();
            if (input.isEmpty()) continue;

            if (input.equals("exit 0")) {
                System.exit(0);
            }

            String[] tokens = {" >> ", " 1>> ", " 2>> ", " > ", " 1> ", " 2> "};
            int redirectPos = -1;
            String foundToken = null;

            for (String token : tokens) {
                int idx = input.lastIndexOf(token);
                if (idx > redirectPos) {
                    redirectPos = idx;
                    foundToken = token;
                }
            }

            String redirectTarget = null;
            boolean append = false;
            boolean isStderr = false;
            boolean hasRedirection = false;
            String cmdPart = input;

            if (redirectPos != -1) {
                hasRedirection = true;
                append = foundToken.contains(">>");
                isStderr = foundToken.contains("2>");
                redirectTarget = input.substring(redirectPos + foundToken.length()).trim();
                cmdPart = input.substring(0, redirectPos).trim();
            }

            List<String> commandArgs = parseCommand(cmdPart);
            if (commandArgs.isEmpty()) continue;

            String cmd = commandArgs.get(0);

            PrintStream outStream = System.out;
            PrintStream errStream = System.err;
            FileOutputStream fos = null;

            if (hasRedirection && redirectTarget != null) {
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

            if (cmd.equals("echo")) {
                StringBuilder sb = new StringBuilder();
                for (int i = 1; i < commandArgs.size(); i++) {
                    sb.append(commandArgs.get(i));
                    if (i < commandArgs.size() - 1) sb.append(" ");
                }
                outStream.println(sb.toString());
            } else if (cmd.equals("pwd")) {
                outStream.println(System.getProperty("user.dir"));
            } else {
                try {
                    ProcessBuilder pb = new ProcessBuilder(commandArgs);
                    if (hasRedirection && redirectTarget != null) {
                        File f = new File(redirectTarget);
                        if (isStderr) {
                            if (append) {
                                pb.redirectError(ProcessBuilder.Redirect.appendTo(f));
                            } else {
                                pb.redirectError(f);
                            }
                            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                        } else {
                            if (append) {
                                pb.redirectOutput(ProcessBuilder.Redirect.appendTo(f));
                            } else {
                                pb.redirectOutput(f);
                            }
                            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                        }
                    } else {
                        pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                    }
                    Process p = pb.start();
                    p.waitFor();
                } catch (IOException e) {
                    System.out.println(cmd + ": command not found");
                }
            }

            if (fos != null) {
                fos.close();
            }
        }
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
                    if (next == '\\' || next == '$' || next == '"' || next == '\n') {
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

            if (c == ' ' && !inSingleQuotes && !inDoubleQuotes) {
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