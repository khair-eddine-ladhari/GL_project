
import os
import time

from dotenv import load_dotenv
from pinecone import Pinecone, DenseVectorQuery
from sentence_transformers import SentenceTransformer

load_dotenv()

INDEX_NAME = os.getenv("PINECONE_INDEX_NAME", "hospital-embeddings")
NAMESPACE = "hospital-demo"

print("Loading embedding model...", flush=True)
model = SentenceTransformer("all-MiniLM-L6-v2")

print("Connecting to Pinecone...", flush=True)
pc = Pinecone(api_key=os.getenv("PINECONE_API_KEY"))
index = pc.Index(INDEX_NAME)


def search_knowledge(question: str, top_k: int = 3):
    # 1. Convert question into a 384-dimensional embedding
    question_embedding = model.encode(
        question,
        normalize_embeddings=True
    ).tolist()

    # 2. Search Pinecone
    response = index.documents.search(
        namespace=NAMESPACE,
        top_k=top_k,
        score_by=[
            DenseVectorQuery(
                field="embedding",
                values=question_embedding
            )
        ],
        include_fields=["text"]
    )

    # 3. Extract matching documents
    results = []

    for match in response.matches:
        results.append({
            "id": match.id,
            "score": match.score,
            "text": match.text
        })

    return results


if __name__ == "__main__":
    question = input("\nEnter a hospital question: ")

    print("\nSearching Pinecone...\n")

    for attempt in range(5):
        results = search_knowledge(question)

        if results:
            break

        if attempt < 4:
            print("Documents not visible yet. Retrying...")
            time.sleep(2)

    if not results:
        print("No matching documents found.")
    else:
        for result in results:
            print("-" * 50)
            print("ID:", result["id"])
            print("Score:", result["score"])
            print("Content:", result["text"])
