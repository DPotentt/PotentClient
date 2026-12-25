//! Makes the keys for signed updates once, and the signed `latest.json` for every release.
//!
//!     cargo run -p potent-release -- keys <folder>
//!     cargo run -p potent-release -- sign <secret key> <version> <address of the files> <notes.txt> <files…>
//!
//! The password of the secret key comes from the terminal, or from POTENT_UPDATE_PASSWORD where nobody can type.

use std::path::Path;
use std::process::ExitCode;

use potent_release::{describe, make_keys, sign, unlock};

fn main() -> ExitCode {
    let arguments: Vec<String> = std::env::args().skip(1).collect();
    let arguments: Vec<&str> = arguments.iter().map(String::as_str).collect();
    let result = match arguments[..] {
        ["keys", folder] => keys(Path::new(folder)),
        ["sign", key, version, address, notes, ref files @ ..] if !files.is_empty() => {
            release(Path::new(key), version, address, Path::new(notes), files)
        }
        _ => Err("Either: keys <folder>, or: sign <secret key> <version> <address> <notes.txt> <files…>".into()),
    };
    match result {
        Ok(()) => ExitCode::SUCCESS,
        Err(e) => {
            eprintln!("{e}");
            ExitCode::FAILURE
        }
    }
}

fn password() -> Result<String, Box<dyn std::error::Error>> {
    if let Ok(password) = std::env::var("POTENT_UPDATE_PASSWORD") {
        return Ok(password);
    }
    eprintln!("The password of the secret key (it can be seen while you type it):");
    let mut line = String::new();
    std::io::stdin().read_line(&mut line)?;
    let password = line.trim_end_matches(['\r', '\n']);
    if password.len() < 8 { Err("It needs at least 8 characters.".into()) } else { Ok(password.to_string()) }
}

fn keys(folder: &Path) -> Result<(), Box<dyn std::error::Error>> {
    let (secret_file, public_file) = (folder.join("potent-update.key"), folder.join("potent-update.pub"));
    if secret_file.exists() {
        // Launchers out there only trust the key they were built with.
        return Err(format!("{} exists already, and is never replaced.", secret_file.display()).into());
    }
    let (secret, public) = make_keys(&password()?)?;
    std::fs::create_dir_all(folder)?;
    potent_launcher_core::fsutil::write_private(&secret_file, secret.as_bytes())?;
    std::fs::write(&public_file, format!("{public}\n"))?;
    println!(
        "Keep {} safe and secret: without it, there can't be updates any more, and whoever has it can make some.",
        secret_file.display()
    );
    println!("Build releases with POTENT_UPDATE_KEY={public}");
    Ok(())
}

fn release(
    key: &Path,
    version: &str,
    address: &str,
    notes: &Path,
    files: &[&str],
) -> Result<(), Box<dyn std::error::Error>> {
    if version != potent_launcher_core::VERSION {
        return Err(format!(
            "The launcher in this folder is version {}, not {version}.",
            potent_launcher_core::VERSION
        )
        .into());
    }
    let secret = unlock(&std::fs::read_to_string(key)?, &password()?)?;
    let files: Vec<&Path> = files.iter().map(Path::new).collect();
    let text = describe(version, std::fs::read_to_string(notes)?.trim(), address, &files)?;
    std::fs::write("latest.json.minisig", sign(&secret, &text, version)?)?;
    std::fs::write("latest.json", text)?;
    println!("latest.json and latest.json.minisig are ready.");
    Ok(())
}
