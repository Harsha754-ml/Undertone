# Publishing Undertone updates

The Software Update screen reads the latest published GitHub Release. Release assets must include `undertone.apk` and `update.json`, which the release workflow creates after building, testing and verifying the APK. The installer verifies the checksum, package, version, Android compatibility and signing certificate before opening Android's installer.

## Signing setup

Protect the keystore and passwords with an offline backup. Losing the key prevents future releases from updating existing installations. Never commit the keystore or passwords.

In PowerShell on the Windows machine, choose a secure private location and substitute your own alias. Android Studio's bundled keytool is shown here.

```powershell
$keytool = "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe"
& $keytool -genkeypair -v -keystore "$env:USERPROFILE\undertone-release.jks" -alias undertone -keyalg RSA -keysize 4096 -validity 10000
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$env:USERPROFILE\undertone-release.jks")) | Set-Clipboard
```

Enter strong passwords when prompted. The second command copies the encoded private key to the clipboard. Clear the clipboard after adding the secret with `Set-Clipboard -Value ""`.

On GitHub open the repository, **Settings → Secrets and variables → Actions → New repository secret**. Create these four secrets.

| Secret | Value |
| --- | --- |
| `UNDERTONE_KEYSTORE_BASE64` | The clipboard value generated above |
| `UNDERTONE_STORE_PASSWORD` | Keystore password |
| `UNDERTONE_KEY_ALIAS` | `undertone`, or the alias chosen above |
| `UNDERTONE_KEY_PASSWORD` | Key password |

Open **Actions → Publish Android release → Run workflow** and enter a higher semantic version. The workflow derives the version code from the run number, validates it against the previous release, runs tests and lint, verifies the signed package and certificate, then publishes the release and checksum. All subsequent releases must use the same key.

The local Android debug keystore matches the public signing certificate of the preserved 0.3.0 debug APK (SHA-256 `cd0b6f6614346f59fd742a1067bb380634c237a87cdf21b3c2f004b17d2544c0`). Compare the certificate of the APK installed on the phone before relying on that match. A freshly generated release key cannot install over a debug-signed installation. Android normally deletes private app data when uninstalling, and Undertone currently disables Android backup. Export playlists and preserve music files before any required reinstall. Reusing a debug key has security implications because its standard password is widely known.

To use the matching local debug key instead of creating a new release key, copy it to the clipboard with:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$env:USERPROFILE\.android\debug.keystore")) | Set-Clipboard
```

Set `UNDERTONE_KEYSTORE_BASE64` to the clipboard value, `UNDERTONE_KEY_ALIAS` to `androiddebugkey`, and both password secrets to `android`. Clear the clipboard after saving the secret. Keep a secure backup of the keystore.

GitHub access and configured secrets are needed to execute the release workflow. Update installation requires Android's permission to install apps from Undertone and confirmation in the system installer.
