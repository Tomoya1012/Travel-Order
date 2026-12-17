using System;
using System.Diagnostics;
using System.IO;
using System.Windows.Forms;

internal static class Launcher {
    [STAThread] private static void Main() {
        Application.EnableVisualStyles();
        string package = AppDomain.CurrentDomain.BaseDirectory;
        string script = Path.Combine(package, "Manager.ps1");
        if (!File.Exists(script)) {
            MessageBox.Show("The HRMIS package is incomplete. Ask your IT administrator for the complete package.", "HRMIS Server Manager");
            return;
        }
        try {
            Process.Start(new ProcessStartInfo {
                FileName=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.System), @"WindowsPowerShell\v1.0\powershell.exe"),
                Arguments="-NoProfile -STA -ExecutionPolicy RemoteSigned -File \""+script+"\"",
                UseShellExecute=true, Verb="runas", WindowStyle=ProcessWindowStyle.Hidden,
                WorkingDirectory=package
            });
        } catch {
            MessageBox.Show("HRMIS was not started. Windows administrator permission is needed for server controls. You can try again.", "HRMIS Server Manager");
        }
    }
}
