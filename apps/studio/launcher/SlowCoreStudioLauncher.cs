using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Text;

namespace SlowCoreStudioLauncher
{
    internal static class Program
    {
        private static string FindRepoRoot(string startDir)
        {
            DirectoryInfo current = new DirectoryInfo(startDir);
            while (current != null)
            {
                string candidate = Path.Combine(current.FullName, "start_app.py");
                if (File.Exists(candidate))
                {
                    return current.FullName;
                }
                current = current.Parent;
            }
            return null;
        }

        private static bool HasArg(string[] args, string target)
        {
            foreach (string arg in args)
            {
                if (string.Equals(arg, target, StringComparison.OrdinalIgnoreCase))
                {
                    return true;
                }
            }
            return false;
        }

        private static string QuoteArg(string value)
        {
            if (string.IsNullOrEmpty(value))
            {
                return "\"\"";
            }
            bool needsQuotes = false;
            foreach (char ch in value)
            {
                if (char.IsWhiteSpace(ch) || ch == '"')
                {
                    needsQuotes = true;
                    break;
                }
            }
            if (!needsQuotes)
            {
                return value;
            }
            StringBuilder sb = new StringBuilder();
            sb.Append('"');
            foreach (char ch in value)
            {
                if (ch == '"')
                {
                    sb.Append("\\\"");
                }
                else
                {
                    sb.Append(ch);
                }
            }
            sb.Append('"');
            return sb.ToString();
        }

        private static void PauseIfInteractive(bool checkOnly)
        {
            if (checkOnly)
            {
                return;
            }
            try
            {
                if (!Console.IsInputRedirected)
                {
                    Console.WriteLine();
                    Console.WriteLine("Pressione qualquer tecla para fechar esta janela...");
                    Console.ReadKey(true);
                }
            }
            catch
            {
                // Ignora quando executado sem console interativo.
            }
        }

        private static int Main(string[] args)
        {
            try
            {
                Console.Title = "SlowCore Studio — Estúdio Web Local";
                Console.OutputEncoding = Encoding.UTF8;
            }
            catch
            {
                // Continua mesmo sem console anexado.
            }

            bool checkOnly = HasArg(args, "--check-only");
            string repoRoot = FindRepoRoot(AppDomain.CurrentDomain.BaseDirectory);
            if (string.IsNullOrEmpty(repoRoot))
            {
                Console.Error.WriteLine("[ERRO] Não foi possível localizar start_app.py a partir do executável.");
                PauseIfInteractive(checkOnly);
                return 1;
            }

            string venvPython = Path.Combine(
                repoRoot,
                "apps",
                "studio",
                "backend",
                ".venv",
                "Scripts",
                "python.exe"
            );
            if (!File.Exists(venvPython))
            {
                Console.Error.WriteLine("[ERRO] Ambiente Python .venv do backend não encontrado em apps\\studio\\backend\\.venv.");
                Console.Error.WriteLine("Rode antes:");
                Console.Error.WriteLine("  py -3.12 -m venv apps\\studio\\backend\\.venv");
                Console.Error.WriteLine("  apps\\studio\\backend\\.venv\\Scripts\\pip.exe install -e \"apps/studio/backend[dev]\"");
                PauseIfInteractive(checkOnly);
                return 1;
            }

            List<string> forwardArgs = new List<string>();
            forwardArgs.Add(QuoteArg(Path.Combine(repoRoot, "start_app.py")));
            if (!checkOnly && !HasArg(args, "--reuse-running"))
            {
                forwardArgs.Add("--reuse-running");
            }
            foreach (string arg in args)
            {
                forwardArgs.Add(QuoteArg(arg));
            }

            ProcessStartInfo startInfo = new ProcessStartInfo
            {
                FileName = venvPython,
                Arguments = string.Join(" ", forwardArgs.ToArray()),
                WorkingDirectory = repoRoot,
                UseShellExecute = false
            };

            try
            {
                using (Process proc = Process.Start(startInfo))
                {
                    if (proc == null)
                    {
                        Console.Error.WriteLine("[ERRO] Falha ao iniciar o processo do SlowCore Studio.");
                        PauseIfInteractive(checkOnly);
                        return 1;
                    }
                    proc.WaitForExit();
                    if (proc.ExitCode != 0)
                    {
                        PauseIfInteractive(checkOnly);
                    }
                    return proc.ExitCode;
                }
            }
            catch (Exception ex)
            {
                Console.Error.WriteLine("[ERRO] Exceção ao iniciar o SlowCore Studio: " + ex.Message);
                PauseIfInteractive(checkOnly);
                return 1;
            }
        }
    }
}
