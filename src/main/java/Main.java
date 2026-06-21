import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {
    
    private static class Job {
        int id;
        long pid;
        String command;
        Process process;

        Job(int id, long pid, String command, Process process) {
            this.id = id;
            this.pid = pid;
            this.command = command;
            this.process = process;
        }
    }

    // Extracted to class-level so built-ins can easily modify them
    private static String currentDir = System.getProperty("user.dir");
    private static List<Job> backgroundJobs = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);

        while (true) {
            checkJobs(backgroundJobs, System.out, false);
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

            boolean isBackground = false;
            if (parsedInput.get(parsedInput.size() - 1).equals("&")) {
                isBackground = true;
                parsedInput.remove(parsedInput.size() - 1);
            }

            if (parsedInput.isEmpty()) {
                continue;
            }

            // Split the parsed tokens by the pipe operator "|"
            List<List<String>> pipelineCommands = new ArrayList<>();
            List<String> currentCmd = new ArrayList<>();
            for (String token : parsedInput) {
                if (token.equals("|")) {
                    pipelineCommands.add(currentCmd);
                    currentCmd = new ArrayList<>();
                } else {
                    currentCmd.add(token);
                }
            }
            pipelineCommands.add(currentCmd);

            List<Process> processes = new ArrayList<>();
            List<Thread> copiers = new ArrayList<>();
            InputStream previousOutput = null;

            // Unified Execution Loop for Single Commands AND Pipelines
            for (int k = 0; k < pipelineCommands.size(); k++) {
                List<String> cmdArgs = pipelineCommands.get(k);
                if (cmdArgs.isEmpty()) continue;

                String pipeRedirectTarget = null;
                boolean pipeAppend = false;
                boolean pipeIsStderr = false;
                int pipeRedirectIndex = -1;
                String pipeOperator = null;

                // Check for redirections (>, >>, 2>, etc.) within this stage
                for (int i = 0; i < cmdArgs.size(); i++) {
                    String token = cmdArgs.get(i);
                    if (token.equals(">") || token.equals("1>") || token.equals(">>") || 
                        token.equals("1>>") || token.equals("2>") || token.equals("2>>")) {
                        pipeRedirectIndex = i;
                        pipeOperator = token;
                        break;
                    }
                }

                List<String> cleanArgs;
                if (pipeRedirectIndex != -1) {
                    cleanArgs = new ArrayList<>(cmdArgs.subList(0, pipeRedirectIndex));
                    if (pipeRedirectIndex + 1 < cmdArgs.size()) {
                        pipeRedirectTarget = cmdArgs.get(pipeRedirectIndex + 1);
                    }
                    pipeAppend = pipeOperator.contains(">>");
                    pipeIsStderr = pipeOperator.startsWith("2");
                } else {
                    cleanArgs = cmdArgs;
                }

                if (cleanArgs.isEmpty()) continue;
                String command = cleanArgs.get(0);

                if (isBuiltin(command)) {
                    
                    // Built-ins ignore stdin. Safely discard previous process output to prevent blocking.
                    if (previousOutput != null) {
                        final InputStream toDiscard = previousOutput;
                        Thread t = new Thread(() -> {
                            try {
                                byte[] buf = new byte[8192];
                                while (toDiscard.read(buf) != -1) {}
                            } catch (IOException e) {
                            } finally {
                                try { toDiscard.close(); } catch (IOException e) {}
                            }
                        });
                        t.start();
                        copiers.add(t);
                    }

                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    PrintStream builtinOut = new PrintStream(baos);
                    ByteArrayOutputStream errBaos = new ByteArrayOutputStream();
                    PrintStream actualBuiltinErr = new PrintStream(errBaos);

                    runBuiltin(command, cleanArgs, builtinOut, actualBuiltinErr);
                    builtinOut.flush();
                    actualBuiltinErr.flush();

                    // If it's the last stage, dump it to terminal or file
                    if (k == pipelineCommands.size() - 1) {
                        FileOutputStream fos = null;
                        PrintStream finalOut = System.out;
                        PrintStream finalErr = System.err;
                        
                        if (pipeRedirectTarget != null) {
                            File file = new File(pipeRedirectTarget);
                            if (file.getParentFile() != null) file.getParentFile().mkdirs();
                            fos = new FileOutputStream(file, pipeAppend);
                            if (pipeIsStderr) {
                                finalErr = new PrintStream(fos);
                            } else {
                                finalOut = new PrintStream(fos);
                            }
                        }
                        
                        finalOut.write(baos.toByteArray());
                        finalErr.write(errBaos.toByteArray());
                        finalOut.flush();
                        finalErr.flush();
                        if (fos != null) fos.close();
                        
                        previousOutput = null;
                    } else {
                        // Pass to the next pipeline stage
                        if (pipeRedirectTarget != null && pipeIsStderr) {
                            File file = new File(pipeRedirectTarget);
                            if (file.getParentFile() != null) file.getParentFile().mkdirs();
                            try (FileOutputStream fos = new FileOutputStream(file, pipeAppend)) {
                                fos.write(errBaos.toByteArray());
                            }
                        } else {
                            System.err.write(errBaos.toByteArray());
                        }
                        previousOutput = new ByteArrayInputStream(baos.toByteArray());
                    }

                } else {
                    
                    // External Command
                    ProcessBuilder pb = new ProcessBuilder(cleanArgs);
                    pb.directory(new File(currentDir));

                    if (k == 0) {
                        pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
                    } else {
                        pb.redirectInput(ProcessBuilder.Redirect.PIPE);
                    }

                    if (k == pipelineCommands.size() - 1) {
                        if (pipeRedirectTarget != null && !pipeIsStderr) {
                            File file = new File(pipeRedirectTarget);
                            if (file.getParentFile() != null) file.getParentFile().mkdirs();
                            pb.redirectOutput(pipeAppend ? ProcessBuilder.Redirect.appendTo(file) : ProcessBuilder.Redirect.to(file));
                        } else {
                            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                        }
                        
                        if (pipeRedirectTarget != null && pipeIsStderr) {
                            File file = new File(pipeRedirectTarget);
                            if (file.getParentFile() != null) file.getParentFile().mkdirs();
                            pb.redirectError(pipeAppend ? ProcessBuilder.Redirect.appendTo(file) : ProcessBuilder.Redirect.to(file));
                        } else {
                            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                        }
                    } else {
                        pb.redirectOutput(ProcessBuilder.Redirect.PIPE);
                        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                    }

                    try {
                        Process p = pb.start();
                        processes.add(p);

                        // Start thread to pipe data from previous output into this process's stdin
                        if (k > 0 && previousOutput != null) {
                            final InputStream in = previousOutput;
                            final OutputStream out = p.getOutputStream();
                            Thread t = new Thread(() -> {
                                try {
                                    in.transferTo(out);
                                } catch (IOException e) {
                                    // Expected if process exists early
                                } finally {
                                    try { out.close(); } catch(IOException e){}
                                    try { in.close(); } catch(IOException e){}
                                }
                            });
                            t.start();
                            copiers.add(t);
                        } else if (k > 0) {
                            p.getOutputStream().close();
                        }

                        if (k < pipelineCommands.size() - 1) {
                            previousOutput = p.getInputStream();
                        }
                    } catch (IOException e) {
                        System.err.println(command + ": command not found");
                        if (k > 0 && previousOutput != null) {
                            try { previousOutput.close(); } catch(IOException ex){}
                        }
                        previousOutput = new ByteArrayInputStream(new byte[0]);
                    }
                }
            }

            // Await threads that handle the data pumping
            for (Thread t : copiers) {
                t.join();
            }

            // Handle background tasks or wait for the last external process in the pipeline to finish
            if (!processes.isEmpty()) {
                Process lastP = processes.get(processes.size() - 1);
                
                if (isBackground) {
                    int nextJobId = 1;
                    for (Job job : backgroundJobs) {
                        if (job.id >= nextJobId) {
                            nextJobId = job.id + 1;
                        }
                    }
                    System.out.printf("[%d] %d%n", nextJobId, lastP.pid());
                    backgroundJobs.add(new Job(nextJobId, lastP.pid(), input.trim(), lastP));
                } else {
                    lastP.waitFor();
                }
            }
        }

        scanner.close();
    }

    private static boolean isBuiltin(String command) {
        return command.equals("cd") || command.equals("pwd") || command.equals("echo") 
            || command.equals("type") || command.equals("exit") || command.equals("jobs");
    }

    private static void runBuiltin(String command, List<String> commandArgs, PrintStream outStream, PrintStream errStream) {
        if (command.equals("exit")) {
            int status = 0;
            if (commandArgs.size() >= 2) {
                try { status = Integer.parseInt(commandArgs.get(1)); } catch (NumberFormatException e) { status = 0; }
            }
            System.exit(status);
        } else if (command.equals("cd")) {
            if (commandArgs.size() < 2) return;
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
                try {
                    currentDir = dir.getCanonicalPath();
                } catch (IOException e) {
                    currentDir = dir.getAbsolutePath();
                }
            } else {
                errStream.println("cd: " + path + ": No such file or directory");
            }
        } else if (command.equals("pwd")) {
            outStream.println(currentDir);
        } else if (command.equals("echo")) {
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i < commandArgs.size(); i++) {
                if (i > 1) sb.append(" ");
                sb.append(commandArgs.get(i));
            }
            outStream.println(sb);
        } else if (command.equals("type")) {
            if (commandArgs.size() < 2) return;
            String target = commandArgs.get(1);
            if (isBuiltin(target)) {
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
                if (!found) outStream.println(target + ": not found");
            }
        } else if (command.equals("jobs")) {
            checkJobs(backgroundJobs, outStream, true);
        }
    }

    private static void checkJobs(List<Job> backgroundJobs, PrintStream out, boolean printRunning) {
        List<Job> jobsToRemove = new ArrayList<>();
        
        for (int i = 0; i < backgroundJobs.size(); i++) {
            Job job = backgroundJobs.get(i);
            char marker = ' ';
            
            if (i == backgroundJobs.size() - 1) {
                marker = '+';
            } else if (i == backgroundJobs.size() - 2) {
                marker = '-';
            }
            
            if (job.process.isAlive()) {
                if (printRunning) {
                    out.printf("[%d]%c  Running                 %s%n", job.id, marker, job.command);
                }
            } else {
                String doneCmd = job.command;
                if (doneCmd.endsWith("&")) {
                    doneCmd = doneCmd.substring(0, doneCmd.length() - 1).trim();
                }
                out.printf("[%d]%c  Done                    %s%n", job.id, marker, doneCmd);
                jobsToRemove.add(job);
            }
        }
        
        backgroundJobs.removeAll(jobsToRemove);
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

                if (c == '<' || c == '&' || c == '|') {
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