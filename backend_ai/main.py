
import os

from dotenv import load_dotenv
from fastapi import FastAPI, HTTPException
from pydantic import BaseModel
from google import genai
from pinecone import Pinecone, DenseVectorQuery
from sentence_transformers import SentenceTransformer
from fastapi.middleware.cors import CORSMiddleware
load_dotenv()

app = FastAPI(title="Hospital AI Chatbot")

app.add_middleware(
    CORSMiddleware,
    allow_origins=[
        "http://localhost:5173",
        "http://127.0.0.1:5173",
    ],
    allow_credentials=False,
    allow_methods=["GET", "POST", "OPTIONS"],
    allow_headers=["Content-Type"],
)

# Gemini
client = genai.Client(api_key=os.getenv("GEMINI_API_KEY"))

# Embedding model
model = SentenceTransformer("all-MiniLM-L6-v2")

# Pinecone
pc = Pinecone(api_key=os.getenv("PINECONE_API_KEY"))
index = pc.Index(os.getenv("PINECONE_INDEX_NAME", "hospital-embeddings"))

NAMESPACE = "hospital-demo"


class ChatRequest(BaseModel):
    message: str


def search_knowledge(question: str, top_k: int = 3):
    # Generate question embedding
    embedding = model.encode(
        question,
        normalize_embeddings=True
    ).tolist()

    # Search Pinecone
    response = index.documents.search(
        namespace=NAMESPACE,
        top_k=top_k,
        score_by=[
            DenseVectorQuery(
                field="embedding",
                values=embedding
            )
        ],
        include_fields=["text"]
    )

    # Extract retrieved information
    results = []

    for match in response.matches:
        if match.score >= 0.35:
            results.append(match.text)

    return results


@app.get("/api/health")
def health():
    return {"status": "ok"}


@app.post("/api/chat")
def chat(request: ChatRequest):
    print("1. Request received", flush=True)

    try:
        # Step 1: Retrieve hospital information
        print("2. Searching Pinecone...", flush=True)

        documents = search_knowledge(request.message)

        if not documents:
            return {
                "response": (
                    "I couldn't find verified information about this "
                    "in the hospital knowledge base. Please contact "
                    "hospital reception for assistance."
                )
            }

        context = "\n\n".join(documents)

        # Step 2: Ask Gemini using retrieved context
        print("3. Calling Gemini with retrieved context...", flush=True)

        response = client.models.generate_content(
            model="gemini-3.5-flash",
            contents=f"""
You are a public hospital information assistant.

Answer the patient's question using ONLY the hospital information
provided below.

Hospital information:
{context}

Patient question:
{request.message}

Rules:
- Do not invent hospital information.
- If the information is insufficient, say so.
- Do not diagnose medical conditions.
- Do not prescribe medication.
- Do not access or request private patient records.
- For emergencies, advise the patient to seek immediate emergency assistance.
- Answer clearly and politely.
""",
        )

        print("4. Gemini responded!", flush=True)

        return {"response": response.text}

    except Exception as e:
        print(f"Chat error: {type(e).__name__}: {e}", flush=True)

        raise HTTPException(
            status_code=502,
            detail="AI service temporarily unavailable"
        )


@app.post("/api/test")
def test():
    return {"status": "working"}
