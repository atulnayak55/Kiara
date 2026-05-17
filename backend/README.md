# Kiara Cloud Backend

Development server for using a cloud model as Kiara's planner.

Setup:

```bash
python3 -m venv venv
source venv/bin/activate
pip install -r backend/requirements.txt
cp backend/.env.example backend/.env
```

Edit `backend/.env` with your provider credentials.

Start:

```bash
source venv/bin/activate
uvicorn backend.server:app --host 0.0.0.0 --port 8000
```

Health check:

```bash
curl http://localhost:8000/health
```

Configuration is read from `backend/.env`:

```env
KIARA_CLOUD_PROVIDER=digitalocean
DIGITALOCEAN_TOKEN=...
DIGITALOCEAN_MODEL=llama3.3-70b-instruct
```
