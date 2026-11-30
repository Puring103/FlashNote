use anyhow::{Result, bail};
use gpui_note_editor::document::{BlockKind, Document, EditorState, MarkKind};
use serde_json::{Value, json};

fn utf8_offset(text: &str, offset: usize) -> usize {
    let mut units = 0;
    for (byte, character) in text.char_indices() {
        units += character.len_utf16();
        if units > offset {
            return byte;
        }
    }
    text.len()
}

fn offset(value: &Value, name: &str) -> usize {
    value[name].as_u64().unwrap_or_default() as usize
}

fn snapshot(editor: &EditorState) -> Value {
    let text = editor.document.text();
    let syntax: Vec<_> = editor
        .document
        .blocks
        .iter()
        .map(|block| {
            if !matches!(block.kind, BlockKind::Code { .. }) {
                return Vec::new();
            }
            let mut ranges: Vec<(usize, usize, u32)> = Vec::new();
            let mut start = 0;
            for line in block.text().split_inclusive('\n') {
                let colors = gpui_note_editor::code::code_colors(line);
                for (byte, character) in line.char_indices() {
                    let color = colors[byte];
                    let end = start + character.len_utf16();
                    if let Some(last) = ranges.last_mut().filter(|range| range.2 == color) {
                        last.1 = end;
                    } else {
                        ranges.push((start, end, color));
                    }
                    start = end;
                }
            }
            ranges
        })
        .collect();
    json!({
        "document": editor.document,
        "syntax": syntax,
        "source": editor.document.to_markdown(),
        "text": text,
        "start": text[..editor.selection.anchor].encode_utf16().count(),
        "end": text[..editor.selection.head].encode_utf16().count(),
        "marks": editor.stored_marks
    })
}

pub fn request(input: &str) -> Result<Value> {
    let value: Value = serde_json::from_str(input)?;
    if value["document"].is_null()
        && let Some(source) = value["source"].as_str()
    {
        let document = Document::from_markdown(source);
        let mut parts = Vec::new();
        let mut blocks = Vec::new();
        for block in document.blocks {
            if let BlockKind::Attachment { id, depth, .. } = &block.kind {
                let previous = Document {
                    blocks: std::mem::take(&mut blocks),
                };
                parts.push(snapshot(&EditorState::new(if previous.blocks.is_empty() {
                    Document::default()
                } else {
                    previous
                })));
                let media = Document {
                    blocks: vec![block.clone()],
                };
                parts.push(json!({"id": id, "depth": depth, "source": media.to_markdown()}));
            } else {
                blocks.push(block);
            }
        }
        parts.push(snapshot(&EditorState::new(if blocks.is_empty() {
            Document::default()
        } else {
            Document { blocks }
        })));
        return Ok(json!(parts));
    }
    let mut editor = EditorState::new(serde_json::from_value(value["document"].clone())?);
    let old = editor.document.text();
    let select = |editor: &mut EditorState, text: &str, start, end| {
        editor
            .select(utf8_offset(text, start), utf8_offset(text, end))
            .map_err(anyhow::Error::msg)
    };
    select(
        &mut editor,
        &old,
        offset(&value, "start"),
        offset(&value, "end"),
    )?;
    editor.stored_marks = serde_json::from_value(value["marks"].clone())?;
    let result = match value["action"].as_str().unwrap_or_default() {
        "replace" => {
            let new = value["text"].as_str().unwrap_or_default();
            // Prefer the IME's caret when equally valid diffs exist in repeated text.
            let caret = utf8_offset(new, offset(&value, "nextEnd"));
            let suffix: usize = old
                .chars()
                .rev()
                .zip(new[caret..].chars().rev())
                .take_while(|(a, b)| a == b)
                .map(|(c, _)| c.len_utf8())
                .sum();
            let old_end = old.len() - suffix;
            let new_end = new.len() - suffix;
            let start: usize = old[..old_end]
                .chars()
                .zip(new[..new_end].chars())
                .take_while(|(a, b)| a == b)
                .map(|(c, _)| c.len_utf8())
                .sum();
            let inserted = &new[start..new_end];
            let composing = value["composing"].as_bool().unwrap_or_default();
            let selected = editor.selection.range();
            if !composing && inserted == "\n" && selected == (start..old_end) {
                editor.enter().map_err(anyhow::Error::msg)?;
            } else {
                editor
                    .replace(start..old_end, inserted, !composing)
                    .map_err(anyhow::Error::msg)?;
            }
            if editor.document.text() == new {
                let marks = editor.stored_marks.take();
                select(
                    &mut editor,
                    new,
                    offset(&value, "nextStart"),
                    offset(&value, "nextEnd"),
                )?;
                editor.stored_marks = marks;
            }
            Ok(())
        }
        "bold" => editor.toggle_mark(MarkKind::Bold),
        "italic" => editor.toggle_mark(MarkKind::Italic),
        "check" => editor.set_block(BlockKind::Task {
            checked: false,
            depth: 0,
        }),
        "toggleTask" => editor.toggle_task(offset(&value, "block")),
        "list" => editor.set_block(BlockKind::Bullet { depth: 0 }),
        "ordered" => editor.set_block(BlockKind::Ordered {
            number: 1,
            depth: 0,
        }),
        "quote" => editor.set_block(BlockKind::Quote),
        "code" => {
            let (index, _) = editor.document.locate(editor.selection.head);
            if matches!(editor.document.blocks[index].kind, BlockKind::Code { .. }) {
                editor.exit_code()
            } else {
                editor.set_block(BlockKind::Code {
                    language: String::new(),
                })
            }
        }
        "link" => editor.replace_markdown(editor.selection.range(), "[文字](https://)"),
        _ => bail!("未知编辑操作"),
    };
    result.map_err(anyhow::Error::msg)?;
    Ok(snapshot(&editor))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn mobile_editor_preserves_media_order_and_editing_marks() {
        let parts = request(&json!({"source":"## 标题\n\n[素材](attachment:media?kind=media&depth=1)\n\n- [x] **完成**"}).to_string()).unwrap();
        assert_eq!(parts[0]["text"], "标题");
        assert_eq!(parts[1]["id"], "media");
        assert_eq!(parts[1]["depth"], 1);
        let mut task = parts[2].clone();
        task["action"] = json!("replace");
        task["start"] = json!(2);
        task["end"] = json!(2);
        task["text"] = json!("完成😀");
        task["nextStart"] = json!(4);
        task["nextEnd"] = json!(4);
        task["composing"] = json!(true);
        let updated = request(&task.to_string()).unwrap();
        assert_eq!(updated["source"], "- [x] **完成😀**");
        assert_eq!(updated["end"], 4);
    }
}
