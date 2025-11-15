This is a small chatgpt like interface using the openai chat completion api.
It should store the conversations locally, the chatgpt interface should be
based on bootstrap and use plain javascript for the UI logic.
The local server should be based on Python 3.13.7 and use a sqlite database.
It should serve static files for the UI (html, css, javascript) and have
a REST interface for storing and retrieving conversations. There is no
user management - just a static password configurable for the application.
(single user).
The password should be asked for with prompt(), not in the UI.
The enter button should submit a chat - shift+enter should add a new line.

Basis: Python3, install as venv with uv. Bootstrap from CDN, otherwise
plain Javascript.

