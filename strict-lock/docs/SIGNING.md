# Signing key: create it, store it, back it up

Every StrictLock APK has to be signed with the same key. Android refuses an update that is
signed with a different one, and the only way past that is to uninstall the app first.

You do this once, on your Windows laptop. Do not send the key file or its password to
anyone, including in a chat, and never put either in this repository.

## 1. Create the key

Open **PowerShell** and run these two lines. `keytool` comes with Java, not Android Studio.

```powershell
New-Item -ItemType Directory -Force "$HOME\StrictLock-key"
keytool -genkeypair -storetype PKCS12 -keystore "$HOME\StrictLock-key\strictlock.p12" -alias strictlock -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=StrictLock"
```

It asks for a password twice. Use a long new one (at least 16 characters, letters and
digits only avoids typing trouble). Nothing shows while you type. This one password
protects both the file and the key.

If PowerShell says `keytool` is not recognised, start the second line with
`& "$env:JAVA_HOME\bin\keytool.exe"` in place of `keytool`.

## 2. Make the protected place for it on GitHub

The repository must be public first, because GitHub's free plan offers environments only on
public repositories.

1. Open the repository, then **Settings**, then **Environments**, then **New environment**. If `strict-lock-release` is already listed, open that one instead.
2. Name it exactly `strict-lock-release` and press **Configure environment**.
3. Under **Deployment branches and tags** choose **Selected branches and tags**, press
   **Add deployment branch or tag rule**, type `main` and save. This is what stops a pull
   request build from ever reading the key.

## 3. Add the two secrets

On that same page, under **Environment secrets**, press **Add environment secret** twice.

| Name | Value |
| --- | --- |
| `STRICT_LOCK_KEYSTORE_BASE64` | the key file as text (run the line below, then paste) |
| `STRICT_LOCK_KEYSTORE_PASSWORD` | the password from step 1 |

This line copies the key file as text to your clipboard:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$HOME\StrictLock-key\strictlock.p12")) | Set-Clipboard
```

After pasting, copy something else so the key does not stay on the clipboard. If you use
Windows clipboard history (**Win + V**), delete the entry there too.

Add them under the environment, not under **Secrets and variables > Actions**. The
repository-wide list has no branch rule.

## 4. Keep a private backup

GitHub never shows a secret again, so it is not a backup.

1. Copy `strictlock.p12` from `StrictLock-key` in your user folder to a USB drive or a private cloud folder.
2. Save the password in a password manager, not next to the file.
3. Check the copy opens: run `keytool -list -keystore` followed by the path of the copy, and
   enter the password. It should list one entry called `strictlock`.

If you lose the key, StrictLock still works, but the next version can only be installed after
uninstalling the old one. If someone else gets the key and password, make a new key and
reinstall.

## How the build uses it

- One job, `sign-and-release`, can read the secrets. It runs only for pushes to `main`.
- That job runs no Gradle and no third-party library code. It takes the APK built by the earlier job, signs
  it with Google's `apksigner`, checks it and publishes it.
- It compares the new certificate with the last published APK and stops if they differ.
