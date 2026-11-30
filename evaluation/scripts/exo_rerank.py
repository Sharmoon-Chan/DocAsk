"""Shared rerank input text (Python 3.7, identical to BodyChunker.embeddingText)."""


def embedding_text(heading_path, content):
    if not heading_path:
        return content
    return " > ".join(heading_path) + "\n" + content
