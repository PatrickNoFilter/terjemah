//! terjemah — small offline translator CLI.
//!
//! The binary ships with no models. Language packs (~10 MiB per language,
//! plus a shared ~24 MiB core, gzipped) are downloaded on demand from the
//! tinytranslate repository and cached locally; translation itself is fully
//! offline after that.

use std::env;
use std::fs;
use std::io::{self, Read};
use std::path::PathBuf;
use std::process::exit;

use tinytranslate::{TranslateOptions, Translator};

const MODEL_BASE: &str =
    "https://raw.githubusercontent.com/dkaraush/tinytranslate/main/models";

/// The 82 language codes with packs in tinytranslate's models.json.
const LANGS: &[&str] = &[
    "af", "am", "ar", "as", "az", "ba", "be", "bg", "bn", "bs", "ca", "cs", "cy", "da", "de",
    "el", "en", "es", "et", "fa", "fi", "fr", "gl", "gu", "he", "hi", "hr", "hu", "hy", "id",
    "is", "it", "ja", "jv", "ka", "kk", "km", "kn", "ko", "ku", "ky", "lo", "lt", "lv", "mk",
    "ml", "mn", "mr", "ms", "mt", "my", "ne", "nl", "no", "or", "pa", "pl", "ps", "pt", "ro",
    "ru", "si", "sk", "sl", "so", "sq", "sr", "sv", "ta", "te", "tg", "th", "tk", "tl", "tr",
    "tt", "uk", "ur", "uz", "vi", "yue", "zh",
];

fn data_dir() -> PathBuf {
    if let Ok(d) = env::var("TERJEMAH_HOME") {
        return PathBuf::from(d);
    }
    if let Ok(d) = env::var("XDG_DATA_HOME") {
        return PathBuf::from(d).join("terjemah");
    }
    let home = env::var("HOME").unwrap_or_else(|_| ".".into());
    PathBuf::from(home).join(".local/share/terjemah")
}

fn models_dir() -> PathBuf {
    data_dir().join("models")
}

fn pack_path(name: &str) -> PathBuf {
    models_dir().join(format!("{name}.ttpack"))
}

/// Download via curl (present on Linux/macOS/Windows 10+; honours proxy env).
fn download(url: &str, dest: &std::path::Path) -> Result<(), String> {
    let status = std::process::Command::new("curl")
        .args(["-fSL", "--progress-bar", "-o"])
        .arg(dest)
        .arg(url)
        .status()
        .map_err(|e| format!("run curl: {e} (curl is required to download packs)"))?;
    if status.success() {
        Ok(())
    } else {
        Err(format!("download {url} failed ({status})"))
    }
}

/// Download one pack (`core`, `en`, `en_in`, ...) if not already cached.
fn ensure_pack(name: &str) -> Result<PathBuf, String> {
    let path = pack_path(name);
    if path.exists() && fs::metadata(&path).map(|m| m.len()).unwrap_or(0) > 0 {
        return Ok(path);
    }
    fs::create_dir_all(models_dir()).map_err(|e| e.to_string())?;
    let url = format!("{MODEL_BASE}/{name}.ttpack.gz");
    eprintln!("downloading {name}.ttpack.gz …");
    let gz_path = path.with_extension("ttpack.gz.part");
    download(&url, &gz_path)?;
    let gz = fs::read(&gz_path).map_err(|e| e.to_string())?;
    fs::remove_file(&gz_path).ok();
    let mut raw = Vec::new();
    flate2::read::GzDecoder::new(&gz[..])
        .read_to_end(&mut raw)
        .map_err(|e| format!("gunzip {name}: {e}"))?;
    let tmp = path.with_extension("ttpack.part");
    fs::write(&tmp, &raw).map_err(|e| e.to_string())?;
    fs::rename(&tmp, &path).map_err(|e| e.to_string())?;
    eprintln!("{:.1} MiB", raw.len() as f64 / 1048576.0);
    Ok(path)
}

fn check_lang(code: &str) -> Result<String, String> {
    let c = code.to_ascii_lowercase();
    // Accept locale forms like en-US / id-ID by taking the base code,
    // except yue which is already three letters.
    let base = if LANGS.contains(&c.as_str()) {
        c.clone()
    } else {
        c.split('-').next().unwrap_or("").to_string()
    };
    if LANGS.contains(&base.as_str()) {
        Ok(base)
    } else {
        Err(format!(
            "unknown language '{code}' — run `terjemah langs` for the 82 codes"
        ))
    }
}

fn ensure_pair(src: &str, tgt: &str) -> Result<(), String> {
    for name in [
        "core".to_string(),
        src.to_string(),
        format!("{src}_in"),
        tgt.to_string(),
        format!("{tgt}_out"),
    ] {
        ensure_pack(&name)?;
    }
    Ok(())
}

fn translate(src: &str, tgt: &str, text: &str, opt: TranslateOptions) -> Result<String, String> {
    ensure_pair(src, tgt)?;
    let mut tr = Translator::load_files(
        pack_path("core"),
        pack_path(src),
        pack_path(&format!("{src}_in")),
        pack_path(tgt),
        pack_path(&format!("{tgt}_out")),
    )?;
    let threads = std::thread::available_parallelism()
        .map(|n| n.get())
        .unwrap_or(1)
        .min(4);
    tr.set_threads(threads);
    Ok(tr.translate_with_options(text, opt))
}

fn usage() -> ! {
    eprintln!(
        "terjemah — offline translator (tinytranslate), download only the languages you need\n\n\
         USAGE:\n  \
         terjemah <src> <tgt> [text…]     translate (downloads packs on first use)\n  \
         echo text | terjemah <src> <tgt> translate stdin\n  \
         terjemah download <lang>…        pre-download language packs (+ shared core)\n  \
         terjemah langs                   list the 82 language codes\n  \
         terjemah list                    list downloaded packs\n  \
         terjemah remove <lang>…          delete downloaded packs for a language\n\n\
         OPTIONS:\n  \
         --html       preserve Telegram HTML tags (<b>, <spoiler>, <blockquote>, …)\n  \
         --beam N     1 = greedy/fast, 4 = best quality (default)\n  \
         --formal     formal register\n  \
         --informal   informal register\n\n\
         EXAMPLES:\n  \
         terjemah en id \"The library opens at eight in the morning.\"\n  \
         terjemah id jv \"Terima kasih banyak, sampai jumpa besok pagi.\"\n  \
         terjemah download en id jv\n\n\
         Packs are cached in {} (override with TERJEMAH_HOME).",
        models_dir().display()
    );
    exit(2)
}

fn main() {
    let args: Vec<String> = env::args().skip(1).collect();
    if args.is_empty() || args[0] == "-h" || args[0] == "--help" {
        usage();
    }

    let result: Result<(), String> = (|| {
        match args[0].as_str() {
            "langs" => {
                println!("{}", LANGS.join(" "));
                Ok(())
            }
            "list" => {
                let dir = models_dir();
                println!("packs in {}", dir.display());
                let mut total = 0u64;
                if let Ok(entries) = fs::read_dir(&dir) {
                    let mut names: Vec<_> = entries.flatten().collect();
                    names.sort_by_key(|e| e.file_name());
                    for e in names {
                        let len = e.metadata().map(|m| m.len()).unwrap_or(0);
                        total += len;
                        println!("  {:16} {:6.1} MiB", e.file_name().to_string_lossy(), len as f64 / 1048576.0);
                    }
                }
                println!("total {:.1} MiB", total as f64 / 1048576.0);
                Ok(())
            }
            "download" => {
                if args.len() < 2 {
                    usage();
                }
                ensure_pack("core")?;
                for code in &args[1..] {
                    let lang = check_lang(code)?;
                    for suffix in ["", "_in", "_out"] {
                        ensure_pack(&format!("{lang}{suffix}"))?;
                    }
                    println!("{lang} ready");
                }
                Ok(())
            }
            "remove" => {
                if args.len() < 2 {
                    usage();
                }
                for code in &args[1..] {
                    let lang = check_lang(code)?;
                    for suffix in ["", "_in", "_out"] {
                        let p = pack_path(&format!("{lang}{suffix}"));
                        if p.exists() {
                            fs::remove_file(&p).map_err(|e| e.to_string())?;
                            println!("removed {}", p.display());
                        }
                    }
                }
                Ok(())
            }
            _ => {
                if args.len() < 2 {
                    usage();
                }
                let src = check_lang(&args[0])?;
                let tgt = check_lang(&args[1])?;
                let mut opt = TranslateOptions::default();
                let mut words: Vec<String> = Vec::new();
                let mut i = 2;
                while i < args.len() {
                    match args[i].as_str() {
                        "--html" => opt.is_html = true,
                        "--formal" => opt.ctrl_mask |= 1 << 2,
                        "--informal" => opt.ctrl_mask |= 1 << 1,
                        "--beam" => {
                            i += 1;
                            opt.beam = args
                                .get(i)
                                .and_then(|s| s.parse().ok())
                                .ok_or("--beam needs a number (1, 2 or 4)")?;
                        }
                        w => words.push(w.to_string()),
                    }
                    i += 1;
                }
                let text = if words.is_empty() {
                    let mut s = String::new();
                    io::stdin()
                        .read_to_string(&mut s)
                        .map_err(|e| e.to_string())?;
                    s.trim().to_string()
                } else {
                    words.join(" ")
                };
                if text.is_empty() {
                    usage();
                }
                if src == tgt {
                    println!("{text}");
                    return Ok(());
                }
                println!("{}", translate(&src, &tgt, &text, opt)?);
                Ok(())
            }
        }
    })();

    if let Err(e) = result {
        eprintln!("error: {e}");
        exit(1);
    }
}
