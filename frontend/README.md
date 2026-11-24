# Haven Hospital — frontend

Next.js (App Router) app for the hospital: a public "Visit us" homepage, a staff login, and dashboards for doctors and administrators.

## Run it

Development (hot reload, http://localhost:3000):

```bash
cd frontend
npm install
npm run dev
```

Production:

```bash
npm run build
npm start
```

Use `-- -p 4000` to change the port. Set `API_URL` (environment variable or `.env.local`) to point at another backend (default `http://localhost:8080`). The build downloads the Nunito font, so it needs internet access.

Other scripts: `npm run lint`.

## Pages

| Path | Who | What |
| --- | --- | --- |
| `/` | Public | Visit us: map, emergency number, visiting hours, reception, departments |
| `/login` | Staff | Doctor / administrator sign-in |
| `/doctor` | Doctor | Today: schedule, next patient, mark visits as seen, consultation notes |
| `/doctor/appointments` | Doctor | Search, book, edit and cancel appointments |
| `/doctor/profile` | Doctor | Personal details, working days and hours, password |
| `/admin` | Admin | Overview: staff numbers, doctors on leave |
| `/admin/doctors` | Admin | Add, edit, deactivate doctors; toggle Active / On leave |
| `/admin/users` | Admin | Create accounts, activate/deactivate, reset passwords |
| `/admin/settings` | Admin | Hospital details shown on the public page, visiting hours, account |

## Stack

- Next.js 16 (App Router), React 19
- Tailwind CSS v4 (design tokens in `src/app/globals.css`)
- Motion (`motion/react`) and `tw-animate-css` for animations

## Project layout

```
src/
  app/          Next.js routes, layouts and the /api proxy
  views/        public homepage and staff login screens
  doctor/       doctor dashboard pages and their data store
  admin/        admin dashboard pages and their data store
  components/   shared UI (ui.jsx building blocks, Modal, Toast, DashShell sidebar…)
  services/     api.js (API client), auth.js (login/session), hospital.js (hospital details)
  config/       default hospital details and department list
```

## Backend and database

```
browser → Next.js (/api/*) → Java API (port 8080) → MySQL (hospital_db)
```

The Java API is the `backend/` folder of the GL_project repository. Configure `backend/.env` (copy `.env.example`: `DB_USER`, `DB_PASSWORD`, `ADMIN_EMAIL`, `ADMIN_PASSWORD`) and start it with `run.bat`. It creates and upgrades the tables on start. Then start this app; `src/app/api/[...path]/route.js` forwards every `/api` request to it.

All data comes from the API through `src/services/api.js`, which sends the staff session token. The API checks the token and role on every request; `RequireRole` only redirects the browser. If a token is rejected, the app returns to `/login`.

The homepage assistant calls `/api/assistant/chat`; the Java API forwards it to the optional Python service (`backend_ai`, port 8000).

Check the connection at http://localhost:3000/api/health — `database` should be `ok`.
