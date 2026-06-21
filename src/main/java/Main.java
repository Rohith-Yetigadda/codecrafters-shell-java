import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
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

    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);
        String currentDir = System.getProperty("user.dir");
        
        List<Job> backgroundJobs = new ArrayList<>();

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

            // ============================================
            // NEW PIPELINE LOGIC (For 2+ external commands)
            // ============================================
            if (pipelineCommands.size() > 1) {
                List<ProcessBuilder> pbs = new ArrayList<>();
                boolean validPipeline = true;
                
                for (int k = 0; k < pipelineCommands.size(); k++) {
                    List<String> cmdArgs = pipelineCommands.get(k);
                    
                    if (cmdArgs.isEmpty()) {
                        validPipeline = false;
                        break;
                    }
                    
                    // Allow basic redirections within pipeline stages (e.g. at the end)
                    String pipeRedirectTarget = null;
                    boolean pipeAppend = false;
                    boolean pipeIsStderr = false;
                    int pipeRedirectIndex = -1;
                    String pipeOperator = null;
                    
                    for (int i = 0; i < cmdArgs.size(); i++) {
                        String token = cmdArgs.get(i);
                        if (token.equals(">") || token.equals("1>") || token.equals(">>") || token.equals("1>>") || token.equals("2>") || token.equals("2>>")) {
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
                    
                    ProcessBuilder pb = new ProcessBuilder(cleanArgs);
                    pb.directory(new File(currentDir));
                    
                    // The first process in the pipeline reads from the standard input (terminal)
                    if (k == 0) {
                        pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
                    }
                    
                    // All processes inherit standard error directly to terminal by default
                    pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                    
                    // Handle output for the last process in the pipeline
                    if (k == pipelineCommands.size() - 1) {
                        if (pipeRedirectTarget != null && !pipeIsStderr) {
                            File file = new File(pipeRedirectTarget);
                            if (file.getParentFile() != null) file.getParentFile().mkdirs();
                            pb.redirectOutput(pipeAppend ? ProcessBuilder.Redirect.appendTo(file) : ProcessBuilder.Redirect.to(file));
                        } else {
                            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                        }
                    }
                    
                    if (pipeRedirectTarget != null && pipeIsStderr) {
                        File file = new File(pipeRedirectTarget);
                        if (file.getParentFile() != null) file.getParentFile().mkdirs();
                        pb.redirectError(pipeAppend ? ProcessBuilder.Redirect.appendTo(file) : ProcessBuilder.Redirect.to(file));
                    }
                    
                    pbs.add(pb);
                }
                
                if (validPipeline) {
                    try {
                        // startPipeline automatically connects the processes via OS pipes
                        List<Process> processes = ProcessBuilder.startPipeline(pbs);
                        Process lastProcess = processes.get(processes.size() - 1);
                        
                        if (isBackground) {
                            int nextJobId = 1;
                            for (Job job : backgroundJobs) {
                                if (job.id >= nextJobId) {
                                    nextJobId = job.id + 1;
                                }
                            }
                            System.out.printf("[%d] %d%n", nextJobId, lastProcess.pid());
                            backgroundJobs.add(new Job(nextJobId, lastProcess.pid(), input.trim(), lastProcess));
                        } else {
                            // Only wait for the last process to finish
                            lastProcess.waitFor();
                        }
                    } catch (IOException e) {
                        System.err.println("command not found");
                    }
                }
                
                // Done executing pipeline, loop back to prompt
                continue;
            }

            // ============================================
            // SINGLE COMMAND LOGIC (Existing logic)
            // ============================================
            
            // Reassign to single parsed block
            parsedInput = pipelineCommands.get(0);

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
                
                checkJobs(backgroundJobs, outStream, true);
                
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

                    if (isBackground) {
                        int nextJobId = 1;
                        for (Job job : backgroundJobs) {
                            if (job.id >= nextJobId) {
                                nextJobId = job.id + 1;
                            }
                        }
                        
                        System.out.printf("[%d] %d%n", nextJobId, process.pid());
                        backgroundJobs.add(new Job(nextJobId, process.pid(), input.trim(), process));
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

                // Added "|" to the token split check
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