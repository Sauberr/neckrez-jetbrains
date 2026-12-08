# Neckrez Cloud for JetBrains IDEs

Manage your [Neckrez](https://neckrez.tech) VPS, GPU and CPU servers from IntelliJ IDEA, PyCharm, WebStorm, GoLand, PhpStorm, RubyMine, CLion, Rider and Android Studio (2025.1 and newer).

Neckrez is a cloud reseller: servers from several providers behind one account, billed by the hour, topped up with crypto.

## Features

- **Servers tool window** (right sidebar): status, IP, location and hourly price for every server. It refreshes on its own while a server is installing or rebooting.
- **Right-click a server** to copy the IP or the SSH command, start, stop, reboot, rename, delete (you type the name to confirm) or open it in the dashboard. Double-click copies the IP.
- **Create a server** from the live catalogue: provider, location, plan, OS, name and an SSH key from `~/.ssh/*.pub`. The price is shown before you confirm.
- **Balance in the status bar.** Click it to top up.
- **Settings → Tools → Neckrez**: API URL and API key. The key is kept in the IDE's password safe (macOS Keychain, Windows Credential Manager, KWallet or GNOME Keyring), never in plain text.

## Install

From the IDE: **Settings → Plugins → Marketplace**, search for **Neckrez Cloud**.

Or download the zip from [Releases](https://github.com/Sauberr/neckrez-jetbrains/releases) and use **Settings → Plugins → ⚙ → Install Plugin from Disk…**

## Set up

1. Create an API key at [neckrez.tech/dashboard/api-keys](https://neckrez.tech/dashboard/api-keys). Give it the scopes you need: `read` to list, `deploy` to create, `destroy` to delete.
2. Open the **Neckrez** tool window and click **Set API key**. The key is checked before it is saved.

## Build from source

Requires JDK 21.

```bash
./gradlew buildPlugin      # zip in build/distributions
./gradlew test             # unit tests for the API client
./gradlew runIde           # sandbox IDE with the plugin installed
./gradlew verifyPlugin     # JetBrains Plugin Verifier
```

## Other Neckrez tools

- CLI: [neckrez-cli](https://github.com/Sauberr/neckrez-cli) (`pip install neckrez-cli`, or `docker run ghcr.io/sauberr/neckrez`)
- Python SDK: [neckrez-python](https://github.com/Sauberr/neckrez-python)
- JavaScript SDK: [neckrez-js](https://github.com/Sauberr/neckrez-js)
- VS Code extension: [neckrez-vscode](https://github.com/Sauberr/neckrez-vscode)
- GitHub Action: [neckrez-action](https://github.com/Sauberr/neckrez-action)
- Terraform / OpenTofu provider: [terraform-provider-neckrez](https://github.com/Sauberr/terraform-provider-neckrez)
- MCP server for AI assistants: [neckrez-mcp](https://github.com/Sauberr/neckrez-mcp)
- API docs: [neckrez.tech/docs](https://neckrez.tech/docs)

## License

MIT
