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

For each project add a document store for RAG where one can upload text or markdown files. Those can be used via RAG
from the chats in the project. The files are managed in the project edit window, where the name, description and
sysprompt can be edited. For calculating the embeddings used for RAG use text-embedding-3-large from OpenAI. For now
make an embedding vector for the full document only, calculated on upload, but think of using segmentation later. In the
chat the files should be used as a tool ("search_documentstore") that takes a search description as input, for which the
embedding is calculated and the best matches are given in the tool response. The number of matches should also be a
parameter in the tool call, defaulting to 5. The tool should only be available to the chat when there are actually
documents stored in the project.

Basis: Python3, install as venv with uv. Bootstrap from CDN, otherwise
plain Javascript.

More ideas:
- Add "current date and time" tool that returns the current date and time in ISO format.
- Tree-like conversation, like the actual ChatGPT?
- Move the search agent button into the header line of the assistant messages.
