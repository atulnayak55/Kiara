from __future__ import annotations

import json
import os
from datetime import datetime
from pathlib import Path
from typing import Any

from dotenv import load_dotenv
from fastapi import FastAPI, HTTPException
from google import genai
from google.genai import errors as genai_errors
import requests
from pydantic import BaseModel, Field

# Load .env from the same directory as this script
env_path = Path(__file__).parent / ".env"
load_dotenv(dotenv_path=env_path)

PROVIDER = os.environ.get("KIARA_CLOUD_PROVIDER", "digitalocean").lower()
GEMINI_MODEL = os.environ.get("GEMINI_MODEL", "gemini-2.5-flash")
GEMINI_API_KEY = os.environ.get("GEMINI_API_KEY")
DIGITALOCEAN_MODEL = os.environ.get("DIGITALOCEAN_MODEL", "llama3.3-70b-instruct")
DIGITALOCEAN_TOKEN = os.environ.get("DIGITALOCEAN_TOKEN")
DIGITALOCEAN_BASE_URL = os.environ.get("DIGITALOCEAN_BASE_URL", "https://inference.do-ai.run/v1")

app = FastAPI(title="Kiara Cloud Backend", version="0.2.0")
gemini_client = genai.Client(api_key=GEMINI_API_KEY) if GEMINI_API_KEY else None


class AdviseRequest(BaseModel):
    goal: str
    screen_json: str
    package_name: str | None = None
    previous_actions: list[str] = Field(default_factory=list)
    app_inventory: str | None = None
    user_profile: str | None = None
    app_guide: str | None = None


class RulebookRequest(BaseModel):
    app: str
    package_name: str | None = None
    goal: str | None = None
    traces: list[str] = Field(default_factory=list)
    notes: str | None = None


def require_gemini_client() -> genai.Client:
    if gemini_client is None:
        raise HTTPException(status_code=500, detail="GEMINI_API_KEY is missing")
    return gemini_client


def extract_json_object(text: str) -> dict[str, Any]:
    start = text.find("{")
    end = text.rfind("}")
    if start == -1 or end == -1 or end <= start:
        raise ValueError(f"No JSON object found: {text[:200]}")
    return json.loads(text[start : end + 1])


def model_json(prompt: str) -> dict[str, Any]:
    if PROVIDER == "digitalocean":
        return digitalocean_json(prompt)
    if PROVIDER == "gemini":
        return gemini_json(prompt)
    raise HTTPException(status_code=500, detail=f"Unsupported KIARA_CLOUD_PROVIDER: {PROVIDER}")


def digitalocean_json(prompt: str) -> dict[str, Any]:
    if not DIGITALOCEAN_TOKEN:
        raise HTTPException(status_code=500, detail="DIGITALOCEAN_TOKEN is missing")
    try:
        response = requests.post(
            f"{DIGITALOCEAN_BASE_URL.rstrip('/')}/chat/completions",
            headers={
                "Authorization": f"Bearer {DIGITALOCEAN_TOKEN}",
                "Content-Type": "application/json",
            },
            json={
                "model": DIGITALOCEAN_MODEL,
                "messages": [
                    {"role": "system", "content": "Return strict JSON only. No markdown, no prose."},
                    {"role": "user", "content": prompt},
                ],
                "temperature": 0,
                "max_tokens": 160,
            },
            timeout=90,
        )
    except requests.RequestException as error:
        raise HTTPException(
            status_code=502,
            detail={"message": "DigitalOcean request failed", "error": str(error)},
        ) from error

    if response.status_code >= 400:
        raise HTTPException(
            status_code=response.status_code,
            detail={
                "message": "DigitalOcean inference error",
                "status_code": response.status_code,
                "body": response.text[:1000],
            },
        )

    try:
        data = response.json()
    except ValueError as error:
        raise HTTPException(
            status_code=502,
            detail={
                "message": "DigitalOcean returned non-JSON response",
                "body": response.text[:1000],
            },
        ) from error

    try:
        text = data["choices"][0]["message"]["content"].strip()
    except (KeyError, IndexError, TypeError) as error:
        raise HTTPException(
            status_code=502,
            detail={
                "message": "DigitalOcean response did not include message content",
                "response": data,
            },
        ) from error

    return parse_model_json(text, provider="DigitalOcean")


def gemini_json(prompt: str) -> dict[str, Any]:
    try:
        response = require_gemini_client().models.generate_content(
            model=GEMINI_MODEL,
            contents=prompt,
        )
    except genai_errors.APIError as error:
        raise HTTPException(
            status_code=error.code if isinstance(error.code, int) else 502,
            detail={
                "message": "Gemini API error",
                "status": getattr(error, "status", None),
                "code": getattr(error, "code", None),
                "error": str(error),
            },
        ) from error

    text = (response.text or "").strip()
    return parse_model_json(text, provider="Gemini")


def parse_model_json(text: str, provider: str) -> dict[str, Any]:
    try:
        return extract_json_object(text)
    except Exception as error:
        raise HTTPException(
            status_code=502,
            detail={"message": f"{provider} returned invalid JSON", "raw": text, "error": str(error)},
        ) from error


def active_ui_rules(screen_json: str, goal: str, package_name: str | None) -> str:
    context = f"{package_name or ''}\n{screen_json}\n{goal}".lower()
    if "com.google.android.gm" in context or any(value in context for value in ("email", "gmail", "mail")):
        return """- Gmail/email: open Gmail, click Compose, fill To first, click recipient suggestion/chip if shown, fill Subject if needed, fill body, then click Send.
- To field hints: label "To" or res containing "peoplekit".
- Body field hints: label "Compose email" or res ending in ":id/body"/":id/editor".
- If body text appears in To, clear the wrong field and put the email address in To before continuing.
- Never finish before clicking the Gmail Send button."""
    if "com.whatsapp" in context:
        return """- WhatsApp: use Search, type contact_saved/name, click the chat result, type message, click Send.
- In a chat, after setting text in the Message field, do not click the contact photo/name/header, voice call, video call, or more options.
- If the right-side button says Voice message before typing, type the message first; it becomes the send button after text is present.
- The send button is the round button at the right edge of the message box.
- Do not scroll through chats unless Search is unavailable.
- Finish only after Send was pressed and the input is empty or the sent message is visible."""
    if "com.instagram.android" in context:
        return """- Instagram: use Search or Message tab to find people; do not scroll reels/feed for contacts.
- For DMs, choose the right profile/chat, type message, click Send.
- Finish only after Send was pressed and the message appears sent or input is empty."""
    if any(value in context for value in ("com.lynxspa.prontotreno", "train", "bus", "journey", "station", "transit")):
        return """- Transit apps: after typing a city/station/stop, click the app's suggestion before continuing.
- Use From/To/date/passenger fields directly by label/res.
- Search for journeys only after From and To are selected as station/stop values."""
    if "com.google.android.apps.maps" in context or any(value in context for value in ("navigate", "navigation", "directions", "route")):
        return """- Maps/navigation: search destination, choose the destination result, choose travel mode if requested, then press Start.
- Finish only when active navigation shows Exit/End/Stop navigation."""
    if any(value in context for value in ("chrome", "browser", "website", "url", "http")):
        return """- Browser: use the address/search field, enter the site or query, then continue from the loaded page.
- Prefer visible buttons/links over coordinates."""
    if "com.google.android.googlecamera" in context:
        return "- Camera: tap(0.5,0.88) only for the shutter when the camera preview is visible."
    return "No package-specific rules. Use visible labels, resource ids, and Search fields."


@app.get("/health")
def health() -> dict[str, Any]:
    return {
        "ok": True,
        "provider": PROVIDER,
        "model": DIGITALOCEAN_MODEL if PROVIDER == "digitalocean" else GEMINI_MODEL,
        "has_digitalocean_token": bool(DIGITALOCEAN_TOKEN),
        "has_gemini_api_key": bool(GEMINI_API_KEY),
        "env_path": str(env_path.absolute()),
        "env_exists": env_path.exists(),
    }


@app.post("/advise")
def advise(request: AdviseRequest) -> dict[str, Any]:
    rules = active_ui_rules(request.screen_json, request.goal, request.package_name)
    prompt = f"""
You are Kiara, an Android UI agent.
Given a screen accessibility tree and a user goal, return exactly one JSON action.
Return strict JSON only. No prose. No markdown.

== TERMINATION - READ FIRST ==
When the goal is fully complete:
{{"action":"push_notification","message":"what was done"}}
Never push_notification mid-task.
Do not finish because fields look filled. Finish only after the final action was performed and the current screen proves it.
For email: only finish after Gmail Send was pressed and the compose draft is gone.
For messages: only finish after Send was pressed and the message appears sent or the input is empty.
For navigation: only push_notification after Exit/End/Stop navigation is visible.
If complete but no notification needed: {{"action":null}}

== TIMED TASKS ==
User asks to do something at a future time -> return immediately:
{{"action":"call_again","time":"HH:mm","text":"full task description"}}
If goal starts with "Timed task due now" -> do it now, never return call_again.

== EVENT RULES ==
User asks to do something WHEN a person messages/texts/replies later -> return immediately:
{{"action":"create_rule","event":"message","name":"person","task":"task to do"}}
If goal starts with "Event due now" -> do it now, never return create_rule.

== PERSON LOOKUP ==
Immediate goals involving a named person -> first action MUST be:
{{"action":"fetch_user","name":"firstname"}}
For timed/event rule creation, do not fetch_user first; use call_again/create_rule immediately.
Skip fetch_user only if their profile is already shown.
After fetch_user: use contact_saved for SMS/WhatsApp/call, email for email, instagram for Instagram.
If fetch_user returns no profile -> search for them by name inside the app.

== APP OPENING ==
Prefer direct app actions for common apps:
{{"action":"open_gmail"}}
{{"action":"open_whatsapp"}}
{{"action":"open_instagram"}}
{{"action":"open_maps"}}
Other app forms:
{{"action":"open_app","app":"gmail"}}
{{"action":"open_app","package":"com.whatsapp"}}
Common names: gmail, whatsapp, instagram, maps, chrome, youtube, camera,
calendar, messages, phone, contacts, telegram, settings

== UI ACTIONS ==
{{"action":"click","id":2}}
{{"action":"tap","x":0.5,"y":0.88}}
{{"action":"set_text","id":9,"text":"hello"}}
{{"action":"set_text","text":"hello"}}
{{"action":"clear_text","id":9}}
{{"action":"back"}}
{{"action":"home"}}
{{"action":"swipe_up"}}
{{"action":"swipe_down"}}
{{"action":"swipe_left"}}
{{"action":"swipe_right"}}
{{"action":"swipe_down_notification"}}

== UI RULES ==
- click requires a valid id from current screen. If no matching id -> use tap.
- Never set_text on package dev.kiara.
- clear_text before correcting wrong input.
- Use Search fields instead of scrolling to find contacts or items.
- Prefer precise labeled/res nodes over coordinates.
- Follow the active package rules below.

Goal:
{request.goal}

Package:
{request.package_name or "(unknown)"}

Recent completed actions, oldest to newest. Treat these as already completed, do not repeat them:
{chr(10).join(request.previous_actions) if request.previous_actions else "No previous actions."}

Current time:
{datetime.now().strftime("%H:%M")}

App inventory context, if already available:
{request.app_inventory or "No app inventory context."}

App guide:
{request.app_guide or "No app-specific guide."}

Fetched user profile:
{request.user_profile or "No user profile has been fetched yet."}

Active UI rules for this screen:
{rules}

Current screen:
{request.screen_json}
""".strip()
    return model_json(prompt)


@app.post("/rulebook")
def rulebook(request: RulebookRequest) -> dict[str, Any]:
    prompt = f"""
You create tiny app-specific rulebooks for an on-device Android UI agent.
Distill the traces into short durable rules. Keep it under 700 characters.
Return strict JSON only:
{{"app":"WhatsApp","package":"com.whatsapp","guide":"App guide: WhatsApp\\n- ..."}}

The guide must be concise, action-oriented, and useful for a weaker local model.
Mention stable labels/resource-id hints when available.

App:
{request.app}

Package:
{request.package_name or "(unknown)"}

Goal:
{request.goal or "(not specified)"}

Notes:
{request.notes or "(none)"}

Traces:
{chr(10).join(request.traces) if request.traces else "(none)"}
""".strip()
    data = model_json(prompt)
    guide = str(data.get("guide", "")).strip()
    if not guide:
        raise HTTPException(status_code=502, detail={"message": "Provider returned no guide", "raw": data})
    return data
