# Working in this codebase

For anyone working here, on the laptop or on the phone.

- Read the code before claiming how the app behaves, and cite file and line. Check first that the code matches the
  running build: `build_version` in `pcphone status` against `git rev-parse --short HEAD`.
- Build and tests must pass before every push, except for a change that touches only `.md` files (instructions, skills, docs), which may be pushed without a build. The checks are the `*Check.java` files in `test/local/pcphone`; the
  laptop builds the APK with `build.sh`.
- The repository is public: no personal information of the user anywhere, in files, commit messages or author fields.
- Commit only as python3k.
- The laptop builds, and installs if asked, on a `BUILD_REQUEST` (skill `build-and-install`). Never push to master
  directly from unbuilt work (except changes to `.md` files only).
- A new feature never overlaps with or takes over an existing icon, button, screen or feature. Before designing it
  (mockups included), check in the code what its entry point already does (file and line). If it would collide, do not
  decide yourself: warn the user, explain the conflict plainly (what exists now, with file and line, and what the new
  feature would take over), give the options, and let the user decide.
- Before changing the app's look and feel, first propose mockups of the options (on the phone the `mockup` skill, with
  `draw-icons` for small icons; on the laptop `interactive-mockup`), and build only after the user has chosen one.
- The app's main symbol (currently the robot) looks the same wherever it stands for the app: the floating bubble, the
  launcher icon and the status-bar notification icons (same shape; status-bar icons stay plain white). When it changes
  in one place, change it in all of them in the same commit.
- Code style: no comments except a one-line provisional marker or a hidden constraint; names say what things do;
  small focused classes; no em dashes.
