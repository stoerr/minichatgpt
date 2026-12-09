# TODO

- [ ] Support encrypted content for the reasoning API
  - Already requested (`reasoning.encrypted_content`) and kept within a tool loop (`OpenAiResponsesChatClient`)
  - Missing: persist encrypted reasoning items and send them back in later user turns

- [ ] Maximieren-Button an einzelnen Messages
  - User message: maximize opens a textarea (full-screen editor)
  - Assistant message: normal markdown rendering; double click enters edit mode (edit as usual)

- [x] Change project name on click on project name
  - Inline edit: click name -> text input; Enter saves, Esc cancels
  - Replaces the existing rename dialog trigger (`renameProject` in `projects.js`)

- [ ] Historie: Eingabe von Namen ermöglichen
  - Canvas history: each history entry gets a text label
  - Double click -> input field; Enter saves, Esc discards changes

- [ ] Purge history
  - On opening a chat: delete its canvas history entries older than N days (configurable)
  - Only if the chat has more than M canvas history entries (configurable)
