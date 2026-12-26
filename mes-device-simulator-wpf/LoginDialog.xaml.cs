using System.Windows;

namespace MESDeviceSimulator;

/// <summary>
/// 登录对话框：收集 mes-auth 凭据。
/// <para>刻意不内置任何默认账号密码——之前 admin/admin123 被固化进二进制并每 20 小时自动续期，
/// 只要 mes-auth 网络可达就是一个活凭据。</para>
/// </summary>
public partial class LoginDialog : Window
{
    public LoginDialog()
    {
        InitializeComponent();

        var saved = CredentialStore.Load();
        if (saved.HasValue)
        {
            UsernameInput.Text = saved.Value.Username;
            PasswordInput.Password = saved.Value.Password;
        }

        Loaded += (_, _) =>
        {
            if (string.IsNullOrWhiteSpace(UsernameInput.Text)) UsernameInput.Focus();
            else PasswordInput.Focus();
        };
    }

    /// <summary>登录成功后返回的凭据；取消时为 null。</summary>
    public (string Username, string Password)? Credentials { get; private set; }

    private void OkButton_Click(object sender, RoutedEventArgs e)
    {
        var username = UsernameInput.Text.Trim();
        var password = PasswordInput.Password;

        if (string.IsNullOrWhiteSpace(username) || string.IsNullOrWhiteSpace(password))
        {
            ErrorText.Text = Localization.Instance.T("login.error.empty");
            return;
        }

        try
        {
            if (RememberCheck.IsChecked == true)
            {
                CredentialStore.Save(username, password);
            }
            else
            {
                CredentialStore.Clear();
            }
        }
        catch (Exception ex)
        {
            ErrorText.Text = Localization.Instance.T("login.error.saveFailed", ex.Message);
        }

        Credentials = (username, password);
        DialogResult = true;
    }

    private void CancelButton_Click(object sender, RoutedEventArgs e)
    {
        DialogResult = false;
    }
}