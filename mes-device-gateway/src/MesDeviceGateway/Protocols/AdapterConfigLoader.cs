using System.Text.Json;
using MesDeviceGateway.Config;

namespace MesDeviceGateway.Protocols;

/// <summary>
/// Loads reusable edge adapter templates. A template file may contain either a JSON
/// array of adapters or an object with an <c>Adapters</c> array.
/// </summary>
public static class AdapterConfigLoader
{
    private static readonly JsonSerializerOptions JsonOptions = new()
    {
        PropertyNameCaseInsensitive = true,
        ReadCommentHandling = JsonCommentHandling.Skip,
        AllowTrailingCommas = true
    };

    public static List<AdapterConfig> LoadFile(string path)
    {
        if (string.IsNullOrWhiteSpace(path))
        {
            throw new ArgumentException("Adapter config file path is required.", nameof(path));
        }

        var fullPath = Path.IsPathRooted(path)
            ? path
            : ResolveRelativePath(path);

        if (!File.Exists(fullPath))
        {
            throw new FileNotFoundException($"Adapter config file not found: {fullPath}", fullPath);
        }

        var json = File.ReadAllText(fullPath);
        try
        {
            return Parse(json);
        }
        catch (JsonException ex)
        {
            throw new InvalidOperationException($"Invalid adapter config JSON in {fullPath}: {ex.Message}", ex);
        }
    }

    public static List<AdapterConfig> Parse(string json)
    {
        using var document = JsonDocument.Parse(json, new JsonDocumentOptions
        {
            CommentHandling = JsonCommentHandling.Skip,
            AllowTrailingCommas = true
        });

        var root = document.RootElement;
        var adapters = root.ValueKind switch
        {
            JsonValueKind.Array => JsonSerializer.Deserialize<List<AdapterConfig>>(root.GetRawText(), JsonOptions),
            JsonValueKind.Object when root.TryGetProperty("Adapters", out var adaptersElement) ||
                                      root.TryGetProperty("adapters", out adaptersElement) =>
                JsonSerializer.Deserialize<List<AdapterConfig>>(adaptersElement.GetRawText(), JsonOptions),
            _ => throw new InvalidOperationException(
                "Adapter config must be a JSON array or an object containing an 'Adapters' array.")
        };

        return adapters ?? new List<AdapterConfig>();
    }

    private static string ResolveRelativePath(string path)
    {
        var fromWorkingDirectory = Path.GetFullPath(Path.Combine(Directory.GetCurrentDirectory(), path));
        if (File.Exists(fromWorkingDirectory))
        {
            return fromWorkingDirectory;
        }

        return Path.GetFullPath(Path.Combine(AppContext.BaseDirectory, path));
    }
}
