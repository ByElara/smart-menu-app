#Requires -Version 7.0

if (-not $IsWindows) { throw 'Windows Credential Manager requires Windows.' }

if (-not ('SmartMenuApp.Windows.QwenCredential' -as [type])) {
    Add-Type -ErrorAction Stop -TypeDefinition @'
using System;
using System.ComponentModel;
using System.Diagnostics;
using System.Runtime.InteropServices;
using System.Security;

namespace SmartMenuApp.Windows {
    public static class QwenCredential {
        public const string Target = "SmartMenuApp/DASHSCOPE_API_KEY";
        public const string EnvironmentName = "DASHSCOPE_API_KEY";
        private const uint Generic = 1;
        private const uint LocalMachine = 2;
        private const uint MaxBlobBytes = 2560;
        private const int NotFound = 1168;

        [StructLayout(LayoutKind.Sequential)]
        private struct Credential {
            public uint Flags;
            public uint Type;
            public IntPtr TargetName;
            public IntPtr Comment;
            public System.Runtime.InteropServices.ComTypes.FILETIME LastWritten;
            public uint BlobSize;
            public IntPtr Blob;
            public uint Persist;
            public uint AttributeCount;
            public IntPtr Attributes;
            public IntPtr TargetAlias;
            public IntPtr UserName;
        }

        [DllImport("advapi32.dll", CharSet = CharSet.Unicode, ExactSpelling = true, SetLastError = true)]
        [return: MarshalAs(UnmanagedType.Bool)]
        private static extern bool CredWriteW(ref Credential credential, uint flags);

        [DllImport("advapi32.dll", CharSet = CharSet.Unicode, ExactSpelling = true, SetLastError = true)]
        [return: MarshalAs(UnmanagedType.Bool)]
        private static extern bool CredReadW(string target, uint type, uint flags, out IntPtr credential);

        [DllImport("advapi32.dll", CharSet = CharSet.Unicode, ExactSpelling = true, SetLastError = true)]
        [return: MarshalAs(UnmanagedType.Bool)]
        private static extern bool CredDeleteW(string target, uint type, uint flags);

        [DllImport("advapi32.dll", ExactSpelling = true)]
        private static extern void CredFree(IntPtr buffer);

        public static void Write(string target, SecureString secret) {
            if (secret == null || secret.Length == 0 || secret.Length > MaxBlobBytes / 2)
                throw new InvalidOperationException("Enter a nonempty API Key within the Windows credential size limit.");

            IntPtr targetName = IntPtr.Zero;
            IntPtr blob = IntPtr.Zero;
            try {
                targetName = Marshal.StringToHGlobalUni(target);
                blob = Marshal.SecureStringToGlobalAllocUnicode(secret);
                var credential = new Credential {
                    Type = Generic, TargetName = targetName, Blob = blob,
                    BlobSize = (uint)(secret.Length * 2), Persist = LocalMachine
                };
                ValidateCharacters(credential);
                if (!CredWriteW(ref credential, 0)) throw Error("CredWrite", Marshal.GetLastWin32Error());
            } finally {
                if (blob != IntPtr.Zero) Marshal.ZeroFreeGlobalAllocUnicode(blob);
                if (targetName != IntPtr.Zero) Marshal.FreeHGlobal(targetName);
            }
        }

        public static bool Exists(string target) { return Read(target, null); }

        // Probe the native entry and its format without decoding the secret.
        public static bool Test(string target) { return Read(target, ValidateShape); }

        public static void InjectIntoChild(string target, ProcessStartInfo child) {
            bool found = Read(target, credential => {
                ValidateShape(credential);
                ValidateCharacters(credential);
                child.Environment[EnvironmentName] = Marshal.PtrToStringUni(credential.Blob, (int)credential.BlobSize / 2);
            });
            if (!found) throw new InvalidOperationException("Credential not found. Run setup-qwen-credential.ps1 first.");
        }

        public static bool Delete(string target) {
            if (CredDeleteW(target, Generic, 0)) return true;
            int error = Marshal.GetLastWin32Error();
            if (error == NotFound) return false;
            throw Error("CredDelete", error);
        }

        private static bool Read(string target, Action<Credential> use) {
            IntPtr buffer;
            if (!CredReadW(target, Generic, 0, out buffer)) {
                int error = Marshal.GetLastWin32Error();
                if (error == NotFound) return false;
                throw Error("CredRead", error);
            }

            var credential = default(Credential);
            try {
                credential = Marshal.PtrToStructure<Credential>(buffer);
                if (use != null) use(credential);
                return true;
            } finally {
                try {
                    if (credential.Blob != IntPtr.Zero && credential.BlobSize <= MaxBlobBytes) {
                        for (int index = 0; index < credential.BlobSize; index++) Marshal.WriteByte(credential.Blob, index, 0);
                    }
                } finally {
                    CredFree(buffer);
                }
            }
        }

        private static void ValidateShape(Credential credential) {
            if (credential.Blob == IntPtr.Zero || credential.BlobSize == 0 ||
                credential.BlobSize > MaxBlobBytes || credential.BlobSize % 2 != 0)
                throw new InvalidOperationException("Credential data is empty or invalid. Run setup-qwen-credential.ps1 to replace it.");
        }

        private static void ValidateCharacters(Credential credential) {
            for (int index = 0; index < credential.BlobSize; index += 2) {
                short value = Marshal.ReadInt16(credential.Blob, index);
                if (value < 33 || value > 126)
                    throw new InvalidOperationException("The API Key must contain visible ASCII characters without spaces.");
            }
        }

        private static Win32Exception Error(string operation, int code) {
            return new Win32Exception(code, operation + " failed (Windows error " + code + ").");
        }
    }
}
'@
}
