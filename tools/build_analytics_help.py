"""Bundle the complete analytics guide as offline, Swing-compatible HTML and Markdown."""
from pathlib import Path
import html
import re


def inline(value):
    # Escape documentation before emitting the deliberately small supported Markdown subset.
    value = html.escape(value)
    value = re.sub(r'`([^`]+)`', r'<code>\1</code>', value)
    return re.sub(r'\*\*([^*]+)\*\*', r'<b>\1</b>', value)


def bundle(source, classes):
    markdown = Path(source).read_text(encoding='utf-8')
    lines = markdown.splitlines()
    body, headings = [], []
    index = 0
    while index < len(lines):
        line = lines[index]
        if line.startswith('```'):
            code = []
            index += 1
            while index < len(lines) and not lines[index].startswith('```'):
                code.append(lines[index])
                index += 1
            body.append('<pre>' + html.escape('\n'.join(code)) + '</pre>')
        elif line.startswith('#'):
            match = re.match(r'^(#{1,3}) (.*)', line)
            if match:
                level, title = len(match[1]), match[2]
                anchor = 'section-' + str(len(headings))
                headings.append((anchor, title))
                body.append(f'<a name="{anchor}"></a><h{level}>{inline(title)}</h{level}>')
            else:
                body.append('<p>' + inline(line) + '</p>')
        elif line.startswith('|'):
            rows = []
            while index < len(lines) and lines[index].startswith('|'):
                cells = [cell.strip() for cell in lines[index].strip('|').split('|')]
                if not all(re.fullmatch(r'[:\- ]+', cell) for cell in cells):
                    tag = 'th' if not rows else 'td'
                    rows.append('<tr>' + ''.join(f'<{tag}>{inline(c)}</{tag}>' for c in cells) + '</tr>')
                index += 1
            body.append('<table border="1" cellspacing="0" cellpadding="8" width="100%">' + ''.join(rows) + '</table>')
            continue
        elif line.startswith('- '):
            body.append('<p>&bull; ' + inline(line[2:]) + '</p>')
        elif line.strip():
            body.append('<p>' + inline(line) + '</p>')
        index += 1
    toc = '<p>' + ' &nbsp; | &nbsp; '.join(f'<a href="#{a}">{html.escape(t)}</a>' for a, t in headings[1:]) + '</p>'
    document = '''<html><head><meta charset="UTF-8"><style>
body {font-family: "Microsoft YaHei UI"; font-size: 14px; color: #23334b; margin: 22px;}
h1 {font-size: 22px; margin-bottom: 16px;} h2 {font-size: 17px; margin-top: 26px; color: #172b48;}
p {margin-top: 10px; margin-bottom: 12px;} a {color: #245cf4;}
code,pre {font-family: Consolas; font-size: 13px; background-color: #f1f5fb;}
pre {padding: 12px; margin-top: 12px; margin-bottom: 14px;} th {background-color: #edf3fd; text-align: left;}
td,th {border-color: #dce4f1;} table {margin-top: 12px; margin-bottom: 16px;}
</style></head><body>''' + toc + '\n'.join(body) + '</body></html>'
    target = Path(classes) / 'com/loglens/desktop/help'
    target.mkdir(parents=True, exist_ok=True)
    (target / 'analytics.md').write_text(markdown, encoding='utf-8')
    (target / 'analytics.html').write_text(document, encoding='utf-8')
    return len(headings), len(markdown)


if __name__ == '__main__':
    import sys
    print('Bundled analytics guide:', bundle(sys.argv[1], sys.argv[2]))
