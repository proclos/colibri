export async function initXmlCompletion(widgetVarName) {
    const widget = PF(widgetVarName);
    if (!widget) return;
    await widget.whenReady();
    window.monaco.languages.registerCompletionItemProvider('xml', {
        triggerCharacters: ['<', '/'],
        provideCompletionItems: function (model, position) {
            const lineContent = model.getLineContent(position.lineNumber);
            const beforeCursor = lineContent.slice(0, position.column - 1);
            const typed = beforeCursor.match(/<\/?$/); // "<" or "</" just typed
            const tagName = typed ? openTag(beforeCursor.slice(0, typed.index)) : null;
            if (tagName) {
                return { suggestions: [createCloseTagSuggestion(position, typed[0].length, tagName)] };
            }
            return { suggestions: [] };
        },
    });

}

/** The name of the last tag of the text that is still open, without its attributes; null if there is none. */
export function openTag(text) {
    const open = [];
    for (const tag of text.matchAll(/<(\/?)([^\s\/>!?]+)[^>]*?(\/?)>/g)) {
        if (tag[1]) {
            open.pop();
        } else if (!tag[3]) {
            open.push(tag[2]);
        }
    }
    return open.length ? open[open.length - 1] : null;
}

function createCloseTagSuggestion(position, typedLength, tagName) {
    const closingTag = '</' + tagName + '>';
    return {
        label: closingTag,
        kind: monaco.languages.CompletionItemKind.Property,
        insertText: closingTag,
        // replaces the "<" or "</" already typed
        range: new monaco.Range(position.lineNumber, position.column - typedLength, position.lineNumber, position.column),
    };
}
