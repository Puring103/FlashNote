/// Lightweight lexical highlighting: comments, strings, numbers and common keywords.
pub fn code_colors(line: &str) -> Vec<u32> {
    let bytes = line.as_bytes();
    let mut colors = vec![0x303a40; bytes.len()];
    let mut i = 0;
    while i < bytes.len() {
        let start = i;
        if bytes[i] == b'#' || (bytes[i] == b'/' && bytes.get(i + 1) == Some(&b'/')) {
            colors[i..].fill(0x7b8575);
            break;
        } else if matches!(bytes[i], b'"' | b'\'' | b'`') {
            let quote = bytes[i];
            i += 1;
            while i < bytes.len() {
                if bytes[i] == b'\\' {
                    i = (i + 2).min(bytes.len());
                } else {
                    let c = bytes[i];
                    i += 1;
                    if c == quote {
                        break;
                    }
                }
            }
            colors[start..i].fill(0x8a623e);
        } else if bytes[i].is_ascii_digit() {
            i += 1;
            while i < bytes.len() && (bytes[i].is_ascii_alphanumeric() || bytes[i] == b'.') {
                i += 1;
            }
            colors[start..i].fill(0x95647c);
        } else if bytes[i].is_ascii_alphabetic() || bytes[i] == b'_' {
            i += 1;
            while i < bytes.len() && (bytes[i].is_ascii_alphanumeric() || bytes[i] == b'_') {
                i += 1;
            }
            if matches!(
                &line[start..i],
                "fn" | "let"
                    | "mut"
                    | "pub"
                    | "use"
                    | "impl"
                    | "struct"
                    | "enum"
                    | "if"
                    | "else"
                    | "for"
                    | "while"
                    | "return"
                    | "match"
                    | "const"
                    | "function"
                    | "class"
                    | "import"
                    | "from"
                    | "def"
                    | "in"
                    | "async"
                    | "await"
                    | "true"
                    | "false"
                    | "null"
                    | "None"
                    | "self"
                    | "this"
            ) {
                colors[start..i].fill(0x406e9b);
            }
        } else {
            i += 1;
        }
    }
    colors
}
