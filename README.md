https://youtube.com/shorts/d7jZZw29Qqw?is=BBDkDrjygftn5-XI

Kiara is an Android AI agent that reads the current accessibility tree, chooses one UI action at a time, and executes multi-step phone tasks such as messaging, navigation, reminders, and app workflows.

The app supports two planner modes:

- **Cloud**: sends a compact screen tree to the Kiara backend for stronger reasoning.
- **Local**: uses an on-device LiteRT-LM model for privacy-oriented simple actions.

For the hackathon APK, Cloud mode is the intended path. Local model setup requires a separate model download/token flow.

## Android App

Build:

```bash
source env.sh
gradle :app:assembleDebug
```

The app needs:

- Accessibility permission, so Kiara can parse visible UI state.
- Notification permission, so it can report task completion and run reminder/event flows.
- Notification listener permission for event-based message rules.

## Backend

The FastAPI backend lives in `backend/`.

```bash
python3 -m venv venv
source venv/bin/activate
pip install -r backend/requirements.txt
cp backend/.env.example backend/.env
uvicorn backend.server:app --host 0.0.0.0 --port 8000
```

Do not commit real `.env` files or API keys.
