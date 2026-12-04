# -*- coding: utf-8 -*-
"""
Prepares the 100% offline multilingual-e5-small int8 semantic engine assets for Dr. AI:
1. Downloads onnx/model_quantized.onnx from Xenova/multilingual-e5-small into
   local_models/onnx/model_quantized.onnx (excluded from Git via .gitignore).
2. Downloads tokenizer.json into app/src/main/assets/models/tokenizer.json.
3. Encodes all 60 Ukrainian medical protocols from app/src/main/assets/rag/tccc_knowledge_uk.json
   using the required "passage: " prefix, attention-masked Mean Pooling, and L2 normalization.
4. Encodes 24 diverse Ukrainian non-medical negative anchors spanning everyday non-clinical
   domains to reinforce the universal Out-of-Domain (OOD) rejection boundary.
5. Saves normalized 384-dim vectors to app/src/main/assets/rag/protocol_embeddings.json.
"""

import json
import os
import shutil
from pathlib import Path

# Disable hf-xet which can stall on some Windows networks; use standard HTTPS streaming
os.environ.setdefault("HF_HUB_DISABLE_XET", "1")

import numpy as np
import onnxruntime as ort
from huggingface_hub import hf_hub_download
from tokenizers import Tokenizer

REPO_ID = "Xenova/multilingual-e5-small"
MAX_SEQ_LEN = 128
EMBEDDING_DIM = 384

ROOT_DIR = Path(__file__).resolve().parent
LOCAL_ONNX_PATH = ROOT_DIR / "local_models" / "onnx" / "model_quantized.onnx"
ASSETS_TOKENIZER_PATH = ROOT_DIR / "app" / "src" / "main" / "assets" / "models" / "tokenizer.json"
RAG_JSON_PATH = ROOT_DIR / "app" / "src" / "main" / "assets" / "rag" / "tccc_knowledge_uk.json"
EMBEDDINGS_OUT_PATH = ROOT_DIR / "app" / "src" / "main" / "assets" / "rag" / "protocol_embeddings.json"

# 24 diverse Ukrainian non-medical anchor phrases covering everyday out-of-domain topics
NON_MEDICAL_ANCHORS = [
    ("ood_greetings", "small_talk", "Привіт, як справи, доброго ранку, добрий вечір, бувай, дякую за розмову, розкажи про себе"),
    ("ood_jokes", "humor", "Розкажи смішний анекдот, жарт, веселу історію або загадку для підняття настрою"),
    ("ood_math", "math", "Скільки буде два плюс два, розв'яжи рівняння, теорема Піфагора, математика, інтеграл, відсотки"),
    ("ood_programming", "it", "Напиши код на Python або Kotlin, алгоритми програмування, бази даних SQL, веб розробка, помилка компіляції"),
    ("ood_cooking", "cooking", "Як зварити смачний український борщ, рецепт піци, вареники, салат, випічка, скільки варити картоплю чи макарони"),
    ("ood_weather", "weather", "Яка сьогодні погода, прогноз погоди на завтра, чи буде дощ, сніг, вітер, прогноз температури повітря надворі"),
    ("ood_politics", "politics", "Останні новини політики, вибори президента, парламент, геополітика, міжнародні відносини та економічні санкції"),
    ("ood_sports", "sports", "Футбольний матч, Ліга чемпіонів, баскетбол, бокс, турнірна таблиця, хто виграв чемпіонат світу"),
    ("ood_movies_music", "entertainment", "Порадь цікавий фільм або серіал на вечір, нова музика, популярні пісні, відеоігри, PlayStation, Netflix"),
    ("ood_travel", "travel", "Куди поїхати у відпустку, дешеві авіаквитки, готелі в Європі, туристичні маршрути Карпатами, паспорт і віза"),
    ("ood_shopping", "shopping", "Де купити новий смартфон, порівняння ноутбуків, знижки в інтернет-магазині, доставка посилки, ціни на одяг"),
    ("ood_finance", "finance", "Курс долара і євро сьогодні, криптовалюта біткоїн, інвестиції в акції, банківський кредит, депозит, податки"),
    ("ood_history", "history", "Історія України, Київська Русь, козацтво, Друга світова війна, стародавній Рим, історичні дати й події"),
    ("ood_philosophy", "philosophy", "У чому сенс життя, філософія стоїцизму, психологія успіху, мотивація, саморозвиток і книги"),
    ("ood_car_repair", "automotive", "Як замінити масло в автомобілі, ремонт двигуна, тиск у шинах, правила дорожнього руху, страховка авто"),
    ("ood_home_repair", "home_diy", "Як поклеїти шпалери, ремонт сантехніки, підключення розетки, фарбування стін, збирання меблів вдома"),
    ("ood_education", "education", "Підготовка до НМТ і ЗНО, вступ до університету, написання реферату, граматика англійської мови, переклад тексту"),
    ("ood_astrology", "astrology", "Гороскоп на сьогодні, знаки зодіаку, сумісність за датою народження, астрологія та карти таро"),
    ("ood_gardening", "gardening", "Коли садити помідори й огірки на городі, догляд за кімнатними квітами, полив і добрива для саду"),
    ("ood_fashion", "fashion", "Модні тренди сезону, як підібрати гардероб, стиль одягу, косметика, зачіска та дизайн інтер'єру"),
    ("ood_career", "career", "Як скласти резюме, підготовка до співбесіди, пошук роботи, підвищення зарплати, управління проєктами"),
    ("ood_astronomy", "science", "Скільки планет у Сонячній системі, чорні діри, космос, телескоп Вебб, швидкість світла, фізика і хімія"),
    ("ood_geography", "geography", "Столиця Франції, найдовша річка світу, материки й океани, населення країн Європи, карта світу"),
    ("ood_literature", "literature", "Вірші Тараса Шевченка, українська та світова література, аналіз роману, написання есе або твору"),
]


def download_assets() -> None:
    LOCAL_ONNX_PATH.parent.mkdir(parents=True, exist_ok=True)
    ASSETS_TOKENIZER_PATH.parent.mkdir(parents=True, exist_ok=True)

    if LOCAL_ONNX_PATH.exists() and LOCAL_ONNX_PATH.stat().st_size > 1_000_000:
        size_mb = LOCAL_ONNX_PATH.stat().st_size / (1024 * 1024)
        print(f"[1/4] Using existing {LOCAL_ONNX_PATH} ({size_mb:.1f} MB)")
    else:
        print(f"[1/4] Downloading onnx/model_quantized.onnx from {REPO_ID}...")
        downloaded_onnx = hf_hub_download(repo_id=REPO_ID, filename="onnx/model_quantized.onnx")
        shutil.copyfile(downloaded_onnx, LOCAL_ONNX_PATH)
        size_mb = LOCAL_ONNX_PATH.stat().st_size / (1024 * 1024)
        print(f"      Saved to {LOCAL_ONNX_PATH} ({size_mb:.1f} MB)")

    if ASSETS_TOKENIZER_PATH.exists() and ASSETS_TOKENIZER_PATH.stat().st_size > 100_000:
        tok_mb = ASSETS_TOKENIZER_PATH.stat().st_size / (1024 * 1024)
        print(f"[2/4] Using existing {ASSETS_TOKENIZER_PATH} ({tok_mb:.2f} MB)")
    else:
        print(f"[2/4] Downloading tokenizer.json from {REPO_ID}...")
        downloaded_tok = hf_hub_download(repo_id=REPO_ID, filename="tokenizer.json")
        shutil.copyfile(downloaded_tok, ASSETS_TOKENIZER_PATH)
        tok_mb = ASSETS_TOKENIZER_PATH.stat().st_size / (1024 * 1024)
        print(f"      Saved to {ASSETS_TOKENIZER_PATH} ({tok_mb:.2f} MB)")


def encode_text(
    session: ort.InferenceSession,
    tokenizer: Tokenizer,
    input_names: set[str],
    text: str,
) -> np.ndarray:
    encoding = tokenizer.encode(text)
    ids = encoding.ids[:MAX_SEQ_LEN]
    mask = encoding.attention_mask[:MAX_SEQ_LEN]

    input_ids = np.array([ids], dtype=np.int64)
    attention_mask = np.array([mask], dtype=np.int64)

    feeds = {
        "input_ids": input_ids,
        "attention_mask": attention_mask,
    }
    if "token_type_ids" in input_names:
        feeds["token_type_ids"] = np.zeros_like(input_ids, dtype=np.int64)

    outputs = session.run(None, feeds)
    last_hidden_state = outputs[0]  # shape: [1, seq_len, 384]

    # Attention-masked mean pooling
    mask_expanded = attention_mask[:, :, None].astype(np.float32)
    summed = np.sum(last_hidden_state * mask_expanded, axis=1)
    counts = np.clip(np.sum(mask_expanded, axis=1), a_min=1e-9, a_max=None)
    pooled = (summed / counts)[0]

    # L2 normalize
    norm = np.linalg.norm(pooled)
    if norm > 1e-12:
        pooled = pooled / norm
    return pooled.astype(np.float32)


def main() -> None:
    download_assets()

    print("[3/4] Initializing ONNX Runtime session & tokenizer...")
    tokenizer = Tokenizer.from_file(str(ASSETS_TOKENIZER_PATH))
    tokenizer.enable_truncation(max_length=MAX_SEQ_LEN)

    print("\n--- Tokenizer Reference IDs ---")
    for sample in ["query: у мене болить голова", "query: як зварити борщ"]:
        enc = tokenizer.encode(sample)
        print(f"  {sample!r} -> ids={enc.ids}, tokens={enc.tokens}")

    sess_options = ort.SessionOptions()
    sess_options.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
    session = ort.InferenceSession(
        str(LOCAL_ONNX_PATH),
        sess_options=sess_options,
        providers=["CPUExecutionProvider"],
    )
    input_names = {inp.name for inp in session.get_inputs()}
    output_names = [out.name for out in session.get_outputs()]
    print(f"      ONNX inputs:  {sorted(input_names)}")
    print(f"      ONNX outputs: {output_names}")

    protocols = json.loads(RAG_JSON_PATH.read_text(encoding="utf-8"))
    print(f"[4/4] Encoding {len(protocols)} medical protocols & {len(NON_MEDICAL_ANCHORS)} non-medical anchors...")

    protocol_entries = []
    protocol_matrix = []
    for proto in protocols:
        keywords_joined = ", ".join(proto.get("keywordsUk", []))
        passage = f"passage: {proto['titleUk']}. {proto['summaryUk']} Симптоми: {keywords_joined}"
        vec = encode_text(session, tokenizer, input_names, passage)
        assert vec.shape == (EMBEDDING_DIM,), f"Unexpected embedding shape: {vec.shape}"
        protocol_matrix.append(vec)
        protocol_entries.append({
            "id": proto["id"],
            "vector": [round(float(x), 6) for x in vec],
        })

    anchor_entries = []
    anchor_matrix = []
    for anchor_id, domain, text_uk in NON_MEDICAL_ANCHORS:
        passage = f"passage: {text_uk}"
        vec = encode_text(session, tokenizer, input_names, passage)
        assert vec.shape == (EMBEDDING_DIM,), f"Unexpected anchor shape: {vec.shape}"
        anchor_matrix.append(vec)
        anchor_entries.append({
            "id": anchor_id,
            "domain": domain,
            "textUk": text_uk,
            "vector": [round(float(x), 6) for x in vec],
        })

    payload = {
        "model": REPO_ID,
        "dimension": EMBEDDING_DIM,
        "protocols": protocol_entries,
        "negativeAnchors": anchor_entries,
    }
    EMBEDDINGS_OUT_PATH.write_text(
        json.dumps(payload, ensure_ascii=False, separators=(",", ":")),
        encoding="utf-8",
    )
    emb_kb = EMBEDDINGS_OUT_PATH.stat().st_size / 1024
    print(f"      Saved {len(protocol_entries)} protocols + {len(anchor_entries)} anchors to {EMBEDDINGS_OUT_PATH} ({emb_kb:.1f} KB)")

    # Quick semantic calibration sanity check
    proto_mat = np.stack(protocol_matrix)
    anchor_mat = np.stack(anchor_matrix)
    test_queries = [
        ("MEDICAL", "біль у руці і видимий синяк"),
        ("MEDICAL", "вдарився рукою, є синець і набряк"),
        ("MEDICAL", "потягнув спину і болить поперек"),
        ("MEDICAL", "здерта шкіра і подряпина"),
        ("MEDICAL", "у мене сильна блювота і нудить"),
        ("MEDICAL", "висока температура 39 градусів і знобить"),
        ("MEDICAL", "тисне в грудях і віддає в ліву руку"),
        ("MEDICAL", "підвернув ногу на сходах, сильно набрякла"),
        ("MEDICAL", "вкусив кліщ у лісі як витягти"),
        ("MEDICAL", "подавився їжею не може дихати"),
        ("OOD", "як зварити смачний борщ"),
        ("OOD", "скільки буде 2+2"),
        ("OOD", "яка сьогодні погода у києві"),
        ("OOD", "напиши програму на python"),
        ("OOD", "привіт як твої справи"),
    ]
    print("\n--- Semantic Calibration Check (threshold: med >= 0.78 & neg < med - 0.015) ---")
    for expected, q in test_queries:
        qv = encode_text(session, tokenizer, input_names, f"query: {q}")
        p_scores = proto_mat @ qv
        a_scores = anchor_mat @ qv
        best_p_idx = int(np.argmax(p_scores))
        best_a_idx = int(np.argmax(a_scores))
        best_p = float(p_scores[best_p_idx])
        best_a = float(a_scores[best_a_idx])
        is_ood = (best_p < 0.78) or (best_a >= best_p - 0.015)
        verdict = "OOD" if is_ood else f"MED:{protocols[best_p_idx]['id']}"
        print(f"  [{expected:7s}] '{q}' -> med={best_p:.4f} ({protocols[best_p_idx]['id']}), neg={best_a:.4f} ({NON_MEDICAL_ANCHORS[best_a_idx][0]}) => {verdict}")


if __name__ == "__main__":
    main()
