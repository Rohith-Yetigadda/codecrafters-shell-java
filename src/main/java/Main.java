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

            String redirectTarget = null;
            boolean append = false;
            boolean hasRedirection = false;

            int appendIdx = input.lastIndexOf(" >> ");
            int append1Idx = input.lastIndexOf(" 1>> ");
            int writeIdx = input.lastIndexOf(" > ");
            int write1Idx = input.lastIndexOf(" 1> ");

            int redirectPos = -1;

            if (appendIdx != -1 && appendIdx >= Math.max(writeIdx, write1Idx)) {
                redirectPos = appendIdx;
                append = true;
                hasRedirection = true;
                redirectTarget = input.substring(appendIdx + 4).trim();
            } else if (append1Idx != -1 && append1Idx >= Math.max(writeIdx, write1Idx)) {
                redirectPos = append1Idx;
                append = true;
                hasRedirection = true;
                redirectTarget = input.substring(append1Idx + 5).trim();
            } else if (write1Idx != -1 && write1Idx >= writeIdx) {
                redirectPos = write1Idx;
                append = false;
                hasRedirection = true;
                redirectTarget = input.substring(write1Idx + 4).trim();
            } else if (writeIdx != -1) {
                redirectPos = writeIdx;
                append = false;
                hasRedirection = true;
                redirectTarget = input.substring(writeIdx + 3).trim();
            }

            String cmdPart = input;
            if (hasRedirection) {
                cmdPart = input.substring(0, redirectPos).trim();
            }

            List<String> commandArgs = parseCommand(cmdPart);
            if (commandArgs.isEmpty()) continue;

            String cmd = commandArgs.get(0);

            PrintStream outStream = System.out;
            if (hasRedirection && redirectTarget != null) {
                File file = new File(redirectTarget);
                if (file.getParentFile() != null) {
                    file.getParentFile().mkdirs();
                }
                outStream = new PrintStream(new FileOutputStream(file, append));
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
                        if (append) {
                            pb.redirectOutput(ProcessBuilder.Redirect.appendTo(f));
                        } else {
                            pb.redirectOutput(f);
                        }
                    } else {
                        pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                    }
                    pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                    Process p = pb.start();
                    p.waitFor();
                } catch (IOException e) {
                    System.out.println(cmd + ": command not found");
                }
            }

            if (hasRedirection && redirectTarget != null) {
                outStream.close();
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