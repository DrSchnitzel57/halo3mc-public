"""The setup window: ``python -m installer.setup_gui``."""
from __future__ import annotations

import multiprocessing
import os
import queue
import sys
import threading
import time
import tkinter as tk
from pathlib import Path
from tkinter import filedialog, messagebox, ttk

from converter.h3ek import library, maps
from installer import detect, fabric, job, packager, space

CORE_MP = tuple(m for m in library.HOME if m in maps.MAPS)
EXTRA_MP = tuple((k, v[0]) for k, v in maps.MAPS.items() if k not in CORE_MP)
CAMPAIGN_LEVELS = tuple((k, v[0]) for k, v in maps.LEVELS.items())
PROFILE = "Minecraft Launcher: a profile of its own (recommended)"
BACK, PANEL, TEXT, DIM, LIT = "#11161d", "#171f29", "#dce6f2", "#8ea3b8", "#8fd3ff"


def inside() -> Path:
    """Where what came with the setup lies."""
    return Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parents[1]))


def main_jar() -> Path | None:
    beside = Path(sys.executable).resolve().parent if getattr(sys, "frozen", False) else Path.cwd()
    places = (beside / "halo3mc.jar", inside() / "halo3mc.jar", *sorted((inside() / "fabric/build/libs").glob("halo3mc-[0-9]*.jar")))
    return next((p for p in places if p.is_file() and "all-in-one" not in p.name and "sources" not in p.name), None)


def build_name() -> str:
    """Which build of the setup this is; files that another one made are not gone on with."""
    named = inside() / "build-name.txt"
    return named.read_text(encoding="utf-8").strip() if named.is_file() else "source"


class SetupApp(tk.Tk):
    def __init__(self) -> None:
        super().__init__()
        self.title("halo3mc setup")
        self.configure(bg=BACK)
        self.log_queue: queue.Queue[str] = queue.Queue()
        self.run: job.Run | None = None
        self.job: job.Job | None = None
        self.half = ""
        self.started = 0.0
        self.log_lines: list[str] = []
        self.voices: list[detect.VoiceBank] = []

        self.h3ek_var, self.mcc_var, self.voice_var = tk.StringVar(), tk.StringVar(), tk.StringVar()
        self.mods_var, self.work_var = tk.StringVar(), tk.StringVar(value=str(self._work_folder()))
        self.keep_var, self.loose_var = tk.BooleanVar(value=False), tk.BooleanVar(value=False)
        self.workers_var = tk.IntVar(value=space.hands())
        self.doing_var, self.size_var = tk.StringVar(value="Ready"), tk.StringVar()
        self.mp_vars = {k: tk.BooleanVar(value=True) for k, _ in EXTRA_MP}
        self.sp_vars = {k: tk.BooleanVar(value=False) for k, _ in CAMPAIGN_LEVELS}

        self._style()
        self._build_ui()
        for var in (*self.mp_vars.values(), *self.sp_vars.values()):
            var.trace_add("write", lambda *_: self._size())
        self.mods_var.trace_add("write", lambda *_: self._tick_installed())
        self._autodetect()
        self._size()
        self.protocol("WM_DELETE_WINDOW", self._close)
        self.after(100, self._listen)

    @staticmethod
    def _work_folder() -> Path:
        return Path(os.environ.get("LOCALAPPDATA") or Path.home()) / "halo3mc-setup"

    def _style(self) -> None:
        style = ttk.Style(self)
        style.theme_use("clam")
        style.configure(".", background=PANEL, foreground=TEXT, font=("Segoe UI", 9))
        style.configure("Back.TFrame", background=BACK)
        style.configure("TLabelframe", background=PANEL, bordercolor="#2b3b4e")
        style.configure("TLabelframe.Label", background=PANEL, foreground=LIT, font=("Segoe UI", 10, "bold"))
        style.configure("Header.TLabel", background=BACK, foreground="#e8f3ff", font=("Segoe UI", 15, "bold"))
        style.configure("Sub.TLabel", background=BACK, foreground=DIM)
        style.configure("Dim.TLabel", foreground=DIM)
        style.configure("TEntry", fieldbackground=BACK, foreground=TEXT, insertcolor=TEXT)
        style.configure("TSpinbox", fieldbackground=BACK, foreground=TEXT, arrowcolor=TEXT)
        style.configure("TCombobox", fieldbackground=BACK, foreground=TEXT, arrowcolor=TEXT)
        style.map("TCombobox", fieldbackground=[("readonly", BACK)], foreground=[("readonly", TEXT)])
        style.map("TCheckbutton", background=[("active", PANEL)])
        style.configure("TButton", background="#24313f", foreground=TEXT, bordercolor="#2b3b4e")
        style.map("TButton", background=[("active", "#2f4153"), ("disabled", "#1b2530")], foreground=[("disabled", "#5d6e7f")])
        style.configure("Accent.TButton", background="#1d6fa5", foreground="#ffffff", font=("Segoe UI", 10, "bold"), padding=8)
        style.map("Accent.TButton", background=[("active", "#2686c6"), ("disabled", "#314252")])
        style.configure("TProgressbar", background="#2f9be0", troughcolor="#0b0f14", bordercolor="#2b3b4e")
        self.option_add("*TCombobox*Listbox.background", BACK)
        self.option_add("*TCombobox*Listbox.foreground", TEXT)

    def _build_ui(self) -> None:
        root = ttk.Frame(self, padding=12, style="Back.TFrame")
        root.pack(fill=tk.BOTH, expand=True)
        ttk.Label(root, text="halo3mc setup", style="Header.TLabel").pack(anchor=tk.W)
        ttk.Label(root, style="Sub.TLabel", text="Makes the mod's packs on this computer, from the Halo 3 files you own. "
                  "None of them are downloaded or sent anywhere.").pack(anchor=tk.W, pady=(0, 8))

        places = ttk.LabelFrame(root, text="1. Where things are", padding=8)
        places.pack(fill=tk.X, pady=(0, 8))
        places.columnconfigure(1, weight=1)
        self._row(places, 0, "Halo 3 Editing Kit (H3EK.7z):", ttk.Entry(places, textvariable=self.h3ek_var), self._browse_h3ek)
        self._row(places, 1, "Halo 3 sound folder (halo3/fmod/pc):", ttk.Entry(places, textvariable=self.mcc_var), self._browse_mcc)
        self.voice_combo = ttk.Combobox(places, textvariable=self.voice_var, state="readonly")
        self._row(places, 2, "Voices:", self.voice_combo)
        self.mods_combo = ttk.Combobox(places, textvariable=self.mods_var)
        self._row(places, 3, "Install into:", self.mods_combo, self._browse_mods)
        self._row(places, 4, "Working files:", ttk.Entry(places, textvariable=self.work_var), self._browse_work)

        packs = ttk.LabelFrame(root, text="2. What to install", padding=8)
        packs.pack(fill=tk.X, pady=(0, 8))
        ttk.Label(packs, text=f"Always: weapons, people, vehicles, and the maps {', '.join(maps.MAPS[m][0] for m in CORE_MP)}. "
                  "Run this again whenever you want more or fewer.").pack(anchor=tk.W, pady=(0, 6))
        columns = ttk.Frame(packs)
        columns.pack(fill=tk.X)
        columns.columnconfigure((0, 1), weight=1)
        self._ticks(columns, 0, "More multiplayer maps", EXTRA_MP, self.mp_vars, 4)
        self._ticks(columns, 1, "Campaign levels", CAMPAIGN_LEVELS, self.sp_vars, 2)

        more = ttk.Frame(packs)
        more.pack(fill=tk.X, pady=(6, 0))
        ttk.Checkbutton(more, text="Keep the working files, so that adding maps later is quicker", variable=self.keep_var).grid(row=0, column=0, sticky=tk.W)
        ttk.Checkbutton(more, text="Loose files instead of jars", variable=self.loose_var).grid(row=0, column=1, sticky=tk.W, padx=16)
        ttk.Label(more, text="Work done at once:").grid(row=0, column=2, sticky=tk.W)
        ttk.Spinbox(more, from_=1, to=max(1, os.cpu_count() or 8), textvariable=self.workers_var, width=4).grid(row=0, column=3, padx=6)
        ttk.Label(more, textvariable=self.size_var, style="Dim.TLabel").grid(row=0, column=4, sticky=tk.E, padx=(16, 0))

        bar = ttk.Frame(root, style="Back.TFrame")
        bar.pack(fill=tk.X, pady=(0, 6))
        bar.columnconfigure(2, weight=1)
        self.run_btn = ttk.Button(bar, text="Install", style="Accent.TButton", command=self._start)
        self.run_btn.grid(row=0, column=0, rowspan=2)
        self.stop_btn = ttk.Button(bar, text="Stop", command=self._stop, state=tk.DISABLED)
        self.stop_btn.grid(row=0, column=1, rowspan=2, padx=8, sticky=tk.NS)
        ttk.Label(bar, textvariable=self.doing_var, style="Sub.TLabel").grid(row=0, column=2, sticky=tk.W)
        self.progress = ttk.Progressbar(bar)
        self.progress.grid(row=1, column=2, sticky=tk.EW)

        self.log_box = tk.Text(root, height=4, bg="#0b0f14", fg="#cfe3f5", font=("Consolas", 9), state=tk.DISABLED, wrap=tk.WORD, relief=tk.FLAT)
        self.log_box.pack(fill=tk.BOTH, expand=True)
        self.update_idletasks()
        self.minsize(self.winfo_reqwidth(), self.winfo_reqheight())
        self.geometry(f"{self.winfo_reqwidth()}x{min(self.winfo_reqheight() + 90, self.winfo_screenheight() - 80)}")

    @staticmethod
    def _row(parent: ttk.Widget, row: int, label: str, field: ttk.Widget, browse=None) -> None:
        ttk.Label(parent, text=label).grid(row=row, column=0, sticky=tk.W, pady=2)
        field.grid(row=row, column=1, sticky=tk.EW, padx=6, pady=2)
        if browse:
            ttk.Button(parent, text="Browse...", command=browse).grid(row=row, column=2, pady=2)

    def _ticks(self, parent: ttk.Widget, column: int, title: str, rows, variables: dict[str, tk.BooleanVar], wide: int) -> None:
        box = ttk.LabelFrame(parent, text=title, padding=6)
        box.grid(row=0, column=column, sticky=tk.NSEW, padx=(0, 6) if column == 0 else 0)
        for n, (key, name) in enumerate(rows):
            ttk.Checkbutton(box, text=name, variable=variables[key]).grid(row=n // wide, column=n % wide, sticky=tk.W, padx=3)
        both = ttk.Frame(box)
        both.grid(row=len(rows), column=0, columnspan=wide, sticky=tk.W, pady=(4, 0))
        for text, on in (("All", True), ("None", False)):
            ttk.Button(both, text=text, width=6, command=lambda on=on: [v.set(on) for v in variables.values()]).pack(side=tk.LEFT, padx=(0, 4))

    # ------------------------------------------------------------------ what is chosen

    def _autodetect(self) -> None:
        kit, sound = detect.find_h3ek(), detect.find_mcc_fmod()
        self.h3ek_var.set(str(kit or ""))
        self._say(f"Found the Editing Kit: {kit}" if kit else "The Halo 3 Editing Kit was not found. It is free on Steam, under Tools; or browse to its H3EK.7z.")
        if sound:
            self._sound(sound)
            self._say(f"Found Halo 3's sounds: {sound}")
        else:
            self._say("Halo 3 itself was not found, so nobody would have a voice. Install Halo 3 in the Master Chief Collection, or browse to halo3/fmod/pc.")
        folders = [str(p) for p in detect.find_minecraft_mods()]
        choices = ([PROFILE] if fabric.launcher() else []) + folders + [str(Path.home() / "Desktop" / "halo3mc-mods")]
        self.mods_combo["values"] = choices
        has = next((f for f in folders if packager.installed(Path(f))), None)
        self.mods_var.set(has or choices[0])

    def _sound(self, folder: Path) -> None:
        self.mcc_var.set(str(folder))
        self.voices = detect.list_voices(folder)
        self.voice_combo["values"] = [v.label for v in self.voices]
        self.voice_var.set(self.voices[0].label if self.voices else "")

    def _mods(self) -> Path | None:
        """The mods folder that is chosen, as far as there is one already."""
        chosen = self.mods_var.get().strip()
        if chosen == PROFILE:
            launcher = fabric.launcher()
            return fabric.home(launcher) / "mods" if launcher else None
        return Path(chosen) if chosen else None

    def _tick_installed(self) -> None:
        """Whoever comes back sees what he has."""
        folder = self._mods()
        have = packager.installed(folder) if folder and folder.is_dir() else set()
        if have:
            for key, var in (*self.mp_vars.items(), *self.sp_vars.items()):
                var.set(key in have)

    def _chosen(self) -> tuple[tuple[str, ...], tuple[str, ...]]:
        return (*CORE_MP, *(k for k, v in self.mp_vars.items() if v.get())), tuple(k for k, v in self.sp_vars.items() if v.get())

    def _size(self) -> None:
        self.size_var.set(f"About {space.finished(*map(list, self._chosen())) / 2 ** 30:.0f} GB when finished")

    def _browse_h3ek(self) -> None:
        chosen = filedialog.askopenfilename(title="H3EK.7z, or Cancel to pick a folder it was unpacked to", filetypes=[("H3EK.7z", "*.7z")])
        chosen = chosen or filedialog.askdirectory(title="The folder the kit was unpacked to (with tags in it)")
        if chosen:
            self.h3ek_var.set(chosen)

    def _browse_mcc(self) -> None:
        if chosen := filedialog.askdirectory(title="halo3/fmod/pc in the Master Chief Collection"):
            self._sound(Path(chosen))

    def _browse_mods(self) -> None:
        if chosen := filedialog.askdirectory(title="The mods folder of a Minecraft installation"):
            self.mods_var.set(chosen)

    def _browse_work(self) -> None:
        if chosen := filedialog.askdirectory(title="A folder with room for the working files"):
            self.work_var.set(str(Path(chosen) / "halo3mc-setup"))

    # ------------------------------------------------------------------ the work

    def _start(self) -> None:
        """Looks at everything that could go wrong before hours of work, not after."""
        kit, mods, work = Path(self.h3ek_var.get().strip()), self._mods(), Path(self.work_var.get().strip())
        sound = Path(self.mcc_var.get().strip()) if self.mcc_var.get().strip() else None
        some_maps, some_levels = self._chosen()
        voices = next((v.fsb for v in self.voices if v.label == self.voice_var.get()), None)
        sfx = detect.find_sfx(sound)
        wrong = None
        if not (kit.is_file() or (kit / "tags").is_dir()):
            wrong = "Please choose the H3EK.7z of the Halo 3 Editing Kit. It is free on Steam, under Tools."
        elif mods is None:
            wrong = "Please choose where to install."
        elif packager.busy(mods):
            wrong = "Please close Minecraft first."
        else:
            try:
                wrong = space.short(kit, work, mods, list(some_maps), list(some_levels), sfx is not None, self.keep_var.get())
            except Exception as error:  # noqa: BLE001 - a kit that is broken in whatever way
                wrong = f"The Editing Kit cannot be read: {error}"
        if wrong:
            messagebox.showerror("halo3mc setup", wrong)
            return
        if voices is None and not messagebox.askyesno("halo3mc setup", "Halo 3's voices were not found, so nobody will talk. Go on without them?"):
            return
        self.job = job.Job(kit, work, mods, some_maps, some_levels, voices, sfx, main_jar(), self.loose_var.get(), self.keep_var.get(),
                           max(1, int(self.workers_var.get())), build_name())
        self.run_btn.configure(state=tk.DISABLED)
        self.stop_btn.configure(state=tk.NORMAL)
        self.started = time.monotonic()
        self.log_lines.clear()
        if self.mods_var.get() == PROFILE:
            self._show("Setting up the Minecraft Launcher", 0, 0)
            threading.Thread(target=self._profile, daemon=True).start()
        else:
            self._half("convert")

    def _profile(self) -> None:
        try:
            fabric.add(fabric.launcher(), fabric.memory(space.memory()), self.log_queue.put)
            self.after(0, lambda: self._half("convert"))
        except Exception as error:  # noqa: BLE001
            reason = f"Fabric could not be fetched ({error}). Is this computer online?"
            self.after(0, lambda: self._end(reason))

    def _half(self, what: str) -> None:
        self.half = what
        self.run = job.Run({"convert": job.convert, "install": job.install}[what], self.job)

    def _listen(self) -> None:
        """Hears what the work has to tell; comes back again and again."""
        try:
            while True:
                self._say(self.log_queue.get_nowait())
        except queue.Empty:
            pass
        run = self.run
        gone = run is not None and not run.process.is_alive()
        while self.run is run and run is not None:
            try:
                kind, *what = run.told.get(timeout=0.2) if gone else run.told.get_nowait()
            except queue.Empty:
                if gone:
                    self._end(f"The work ended without a word (code {run.process.exitcode}). Too little memory can be why: try fewer at once.")
                break
            if kind == "say":
                self._say(what[0])
            elif kind == "step":
                self._show(*what)
            elif kind == "failed":
                self._end(what[0])
            else:
                self._done(what[0])
        self.after(100, self._listen)

    def _done(self, failed: list[str]) -> None:
        self.run = None
        if self.half == "install":
            self._end(None)
        elif not failed or messagebox.askyesno("halo3mc setup", f"{len(failed)} things could not be made and will be missing in the game; "
                                               "the log says which. Install the rest anyway?"):
            self._half("install")
        else:
            self._end("Stopped before anything was installed. What was made is kept for the next time.")

    def _end(self, wrong: str | None) -> None:
        self.run = None
        self.run_btn.configure(state=tk.NORMAL)
        self.stop_btn.configure(state=tk.DISABLED)
        self._show("Stopped" if wrong else f"Finished in {self._took()}", 0 if wrong else 1, 1)
        if wrong:
            self._say(wrong)
        kept = self._write_log()
        if wrong:
            messagebox.showerror("halo3mc setup", f"{wrong}\n\nEverything that was said is in {kept}. Press Install to go on from here.")
            return
        how = ("Start the Minecraft Launcher (close it first if it is open) and pick halo3mc next to Play." if self.mods_var.get() == PROFILE else
               f"Everything is in {self.job.mods}.\n\nIt needs Minecraft {fabric.VERSIONS['minecraft']} with Fabric Loader "
               f"{fabric.VERSIONS['loader']} and Fabric API.")
        if self.job.jar is None:
            how += "\n\nhalo3mc.jar itself was not beside this setup: put it into the same folder."
        messagebox.showinfo("halo3mc setup", f"Finished.\n\n{how}")

    def _stop(self) -> None:
        if self.run and messagebox.askyesno("halo3mc setup", "Stop now? What is made so far is kept, and Install goes on from there."):
            run, self.run = self.run, None
            if run:
                run.stop()
            self.run_btn.configure(state=tk.NORMAL)
            self.stop_btn.configure(state=tk.DISABLED)
            self._show("Stopped", 0, 1)

    def _close(self) -> None:
        if self.run:
            if not messagebox.askyesno("halo3mc setup", "It is still working. Stop and close? What is made so far is kept."):
                return
            if self.run:
                self.run.stop()
        self.destroy()

    # ------------------------------------------------------------------ what is shown

    def _took(self) -> str:
        minutes = int((time.monotonic() - self.started) / 60)
        return f"{minutes // 60} h {minutes % 60} min" if minutes >= 60 else f"{minutes} min"

    def _show(self, what: str, done: int, whole: int) -> None:
        moving = str(self.progress["mode"]) == "indeterminate"
        if whole <= 0:
            if not moving:
                self.progress.configure(mode="indeterminate")
                self.progress.start(15)
            self.doing_var.set(f"{what}   ({self._took()})")
            return
        if moving:
            self.progress.stop()
            self.progress.configure(mode="determinate")
        self.progress["value"] = 100 * done / whole
        self.doing_var.set(what if whole == 1 else f"{what}: {done} of {whole}{' %' if whole == 100 else ''}   ({self._took()})")

    def _say(self, text: str) -> None:
        self.log_lines.append(text)
        self.log_box.configure(state=tk.NORMAL)
        self.log_box.insert(tk.END, text + "\n")
        self.log_box.see(tk.END)
        self.log_box.configure(state=tk.DISABLED)

    def _write_log(self) -> Path:
        kept = Path(self.work_var.get()) / "setup.log"
        kept.parent.mkdir(parents=True, exist_ok=True)
        kept.write_text("\n".join(self.log_lines) + "\n", encoding="utf-8")
        return kept


def main() -> int:
    multiprocessing.freeze_support()  # the setup is one file, and is started again for every helper it needs
    if "--selftest" in sys.argv:
        from installer import selftest
        return selftest.main(sys.argv[sys.argv.index("--selftest") + 1:])
    SetupApp().mainloop()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
