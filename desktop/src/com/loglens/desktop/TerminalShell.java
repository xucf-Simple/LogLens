package com.loglens.desktop;

import com.jediterm.core.util.TermSize;
import com.jediterm.terminal.ProcessTtyConnector;
import com.pty4j.PtyProcess;
import com.pty4j.PtyProcessBuilder;
import com.pty4j.WinSize;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

final class TerminalShell extends ProcessTtyConnector {
    private final PtyProcess pty;
    private final String label;
    private final TerminalOutput output;

    private TerminalShell(PtyProcess pty, String label, List<String> command, TerminalOutput output) {
        super(pty, StandardCharsets.UTF_8, command);
        this.pty = pty;
        this.label = label;
        this.output = output;
    }

    static TerminalShell start(String shell, Path directory, boolean integrate, List<String> command,
                               TerminalOutput output) throws IOException {
        Map<String, String> env = new HashMap<>(System.getenv());
        env.put("TERM", "xterm-256color");
        env.put("COLORTERM", "truecolor");
        env.put("PYTHONIOENCODING", "utf-8");
        env.put("PYTHONUTF8", "1");
        String lang = env.get("LANG");
        if (lang == null || (!lang.toLowerCase(Locale.ROOT).contains("utf-8") && !lang.toLowerCase(Locale.ROOT).contains("utf8"))) {
            env.put("LANG", "zh_CN.UTF-8");
        }
        if (command.isEmpty()) {
            command = new ArrayList<>(Collections.singletonList(executable(shell).toString()));
            if (integrate) configureIntegration(shell, command, env);
            else if (shell.endsWith("PowerShell") || shell.equals("PowerShell 7")) Collections.addAll(command, "-NoLogo", "-NoExit", "-Command", POWERSHELL_UTF8);
            else if ("CMD".equals(shell)) Collections.addAll(command, "/K", "chcp 65001 >nul");
            else if ("zsh".equals(shell) || "fish".equals(shell)) command.add("-l");
        }
        PtyProcess process = new PtyProcessBuilder(command.toArray(new String[0])).setEnvironment(env)
            .setDirectory(directory.toString()).setInitialColumns(80).setInitialRows(24)
            .setRedirectErrorStream(true).setUseWinConPty(true).start();
        return new TerminalShell(process, shell, command, output);
    }

    static List<String> available() {
        List<String> names = new ArrayList<>();
        for (String name : Platform.windows()
                ? Arrays.asList("PowerShell 7", "Windows PowerShell", "CMD", "WSL")
                : Arrays.asList("zsh", "bash", "fish")) {
            try { executable(name); names.add(name); }
            catch (IOException ignored) {}
        }
        return names;
    }

    static Path executable(String name) throws IOException {
        String system = System.getenv("SystemRoot");
        Path windows = Paths.get(system == null ? "C:/Windows" : system, "System32");
        switch (name) {
            case "PowerShell 7": return find("pwsh.exe");
            case "Windows PowerShell": return require(windows.resolve("WindowsPowerShell/v1.0/powershell.exe"));
            case "CMD": return require(windows.resolve("cmd.exe"));
            case "WSL": return require(windows.resolve("wsl.exe"));
            case "zsh": return require(Paths.get("/bin/zsh"));
            case "bash": return require(Paths.get("/bin/bash"));
            case "fish": return find("fish");
            default: throw new IOException("未知 Shell");
        }
    }

    static Path find(String command) throws IOException {
        String path = System.getenv("PATH");
        for (String folder : (path == null ? "" : path).split(java.io.File.pathSeparator)) {
            if (folder.isEmpty()) continue;
            try {
                Path candidate = Paths.get(folder.replace("\"", ""), command);
                if (candidate.isAbsolute() && Files.isRegularFile(candidate)) return candidate;
            } catch (InvalidPathException ignored) {}
        }
        if (!Platform.windows()) {
            Path homebrew = Paths.get("/opt/homebrew/bin", command);
            if (Files.isRegularFile(homebrew)) return homebrew;
        }
        throw new IOException("找不到 " + command);
    }

    private static Path require(Path path) throws IOException {
        if (!Files.isRegularFile(path)) throw new IOException("找不到 " + path);
        return path;
    }

    private static synchronized void configureIntegration(String shell, List<String> command, Map<String,String> env) throws IOException {
        if (shell.endsWith("PowerShell") || shell.equals("PowerShell 7")) {
            Collections.addAll(command, "-NoLogo", "-NoExit", "-Command", POWERSHELL);
        } else if ("CMD".equals(shell)) {
            Collections.addAll(command, "/K", "chcp 65001 >nul");
        } else if (shell.equals("bash") || shell.equals("zsh")) {
            Path hooks = StoragePaths.directory("Temp").resolve("terminal-hooks");
            Files.createDirectories(hooks);
            if (shell.equals("bash")) {
                Path rc = hooks.resolve("bashrc");
                Files.write(rc, BASH.getBytes(StandardCharsets.UTF_8));
                Collections.addAll(command, "--rcfile", rc.toString(), "-i");
            } else {
                String userConfig = env.get("ZDOTDIR");
                if (userConfig != null) env.put("LOGLENS_ORIGINAL_ZDOTDIR", userConfig);
                env.put("ZDOTDIR", hooks.toString());env.put("LOGLENS_HOOK_DIR",hooks.toString());
                Files.write(hooks.resolve(".zshenv"), zshSource(".zshenv", false).getBytes(StandardCharsets.UTF_8));
                Files.write(hooks.resolve(".zprofile"), zshSource(".zprofile", false).getBytes(StandardCharsets.UTF_8));
                Files.write(hooks.resolve(".zshrc"), (zshSource(".zshrc", false) + ZSH).getBytes(StandardCharsets.UTF_8));
                Files.write(hooks.resolve(".zlogin"), zshSource(".zlogin", true).getBytes(StandardCharsets.UTF_8));
                Collections.addAll(command, "-l", "-i");
            }
        }
    }

    private static String zshSource(String name, boolean finished) {
        return "if [[ -n ${LOGLENS_ORIGINAL_ZDOTDIR+x} ]]; then ZDOTDIR=$LOGLENS_ORIGINAL_ZDOTDIR; else unset ZDOTDIR; fi\n"
            + "[[ ! -r ${ZDOTDIR:-$HOME}/" + name + " ]] || source \"${ZDOTDIR:-$HOME}/" + name + "\"\n"
            + (finished ? "unset LOGLENS_ORIGINAL_ZDOTDIR LOGLENS_HOOK_DIR\n"
                : "export LOGLENS_ORIGINAL_ZDOTDIR=${ZDOTDIR:-$HOME}\nexport ZDOTDIR=${LOGLENS_HOOK_DIR}\n");
    }

    private static final String POWERSHELL_UTF8 =
        "try { [Console]::InputEncoding = [Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false); $OutputEncoding = [Console]::OutputEncoding } catch {}";
    private static final String POWERSHELL =
        POWERSHELL_UTF8 + "; " +
        "$global:LogLensSavedPrompt = $function:prompt; function global:prompt { " +
        "$llOk = $?; $llCode = if ($llOk) { 0 } else { 1 }; " +
        "$llLocation = $executionContext.SessionState.Path.CurrentFileSystemLocation.Path; " +
        "[Console]::Write(([string][char]27 + ']133;D;' + $llCode + [char]7) + ([string][char]27 + ']133;P;cwd;' + $llLocation + [char]7)); " +
        "& $global:LogLensSavedPrompt }";
    private static final String BASH =
        "[[ ! -r ~/.bashrc ]] || source ~/.bashrc\n" +
        "_loglens_prompt() { local ll_status=$?; printf '\\033]133;D;%s\\007\\033]133;P;cwd;%s\\007' \"$ll_status\" \"$PWD\"; return \"$ll_status\"; }\n" +
        "if [[ $(declare -p PROMPT_COMMAND 2>/dev/null) == 'declare -a'* ]]; then PROMPT_COMMAND=(_loglens_prompt \"${PROMPT_COMMAND[@]}\");\n" +
        "else PROMPT_COMMAND=\"_loglens_prompt${PROMPT_COMMAND:+; $PROMPT_COMMAND}\"; fi\n";
    private static final String ZSH =
        "autoload -Uz add-zsh-hook\n" +
        "_loglens_prompt() { local ll_status=$?; printf '\\033]133;D;%s\\007\\033]133;P;cwd;%s\\007' \"$ll_status\" \"$PWD\"; }\n" +
        "precmd_functions=(_loglens_prompt \"${(@)precmd_functions:#_loglens_prompt}\")\n";

    @Override public int read(char[] text, int offset, int length) throws IOException {
        int count = super.read(text, offset, length);
        if (count > 0) output.accept(text, offset, count);
        return count;
    }
    @Override public String getName() { return label; }
    @Override public void resize(TermSize size) {
        if (pty.isAlive() && size.getColumns() > 0 && size.getRows() > 0) {
            try { pty.setWinSize(new WinSize(size.getColumns(), size.getRows())); }
            catch (IllegalStateException ignored) { if (pty.isAlive()) throw ignored; }
        }
    }
}
