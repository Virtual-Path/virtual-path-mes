using System.IO;
using System.Security.Cryptography;
using System.Text;
using Newtonsoft.Json;

namespace MESDeviceSimulator;

/// <summary>
/// 认证凭据的安全存储。
/// <para>使用 Windows DPAPI（<see cref="ProtectedData"/>）按当前用户加密后落盘，
/// 文件放在 %APPDATA%\MESDeviceSimulator\credentials.dat。其他用户/其他机器无法解密。</para>
/// <para><b>刻意不提供任何默认凭据</b>：模拟器必须由操作者显式输入账号密码，
/// 避免把 admin 口令固化进二进制并自动续期。</para>
/// </summary>
public static class CredentialStore
{
    private const string FileName = "credentials.dat";

    private static string FilePath =>
        Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "MESDeviceSimulator", FileName);

    private sealed record Payload(string Username, string ProtectedPassword);

    /// <summary>读取已保存的凭据；不存在或解密失败返回 null。</summary>
    public static (string Username, string Password)? Load()
    {
        try
        {
            if (!File.Exists(FilePath)) return null;

            var json = File.ReadAllText(FilePath, Encoding.UTF8);
            var payload = JsonConvert.DeserializeObject<Payload>(json);
            if (payload == null || string.IsNullOrWhiteSpace(payload.Username)) return null;

            var cipher = Convert.FromBase64String(payload.ProtectedPassword);
            var plain = ProtectedData.Unprotect(cipher, optionalEntropy: null, scope: DataProtectionScope.CurrentUser);
            return (payload.Username, Encoding.UTF8.GetString(plain));
        }
        catch (Exception ex)
        {
            // DPAPI 密钥不可用（跨机器拷贝配置、账户变更等）——当作未保存，触发重新输入
            System.Diagnostics.Debug.WriteLine($"[CredentialStore] load failed: {ex.Message}");
            return null;
        }
    }

    /// <summary>以 DPAPI（当前用户范围）加密保存凭据。</summary>
    public static void Save(string username, string password)
    {
        var dir = Path.GetDirectoryName(FilePath);
        if (!string.IsNullOrEmpty(dir) && !Directory.Exists(dir)) Directory.CreateDirectory(dir!);

        var plain = Encoding.UTF8.GetBytes(password);
        try
        {
            var cipher = ProtectedData.Protect(plain, optionalEntropy: null, scope: DataProtectionScope.CurrentUser);
            var payload = new Payload(username, Convert.ToBase64String(cipher));
            File.WriteAllText(FilePath, JsonConvert.SerializeObject(payload), Encoding.UTF8);
        }
        finally
        {
            CryptographicOperations.ZeroMemory(plain);
        }
    }

    /// <summary>清除已保存的凭据。</summary>
    public static void Clear()
    {
        try
        {
            if (File.Exists(FilePath)) File.Delete(FilePath);
        }
        catch (Exception ex)
        {
            System.Diagnostics.Debug.WriteLine($"[CredentialStore] clear failed: {ex.Message}");
        }
    }
}