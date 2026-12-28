"""Standalone Windows GUI Setup tool for halo3mc: ``python -m installer.setup_gui``."""
from __future__ import annotations

import os
import queue
import sys
import threading
import tkinter as tk
from pathlib import Path
from tkinter import filedialog, messagebox, ttk

from converter.h3ek import library, maps
from installer import detect, packager

CORE_MP = tuple(m for m in library.HOME if m in maps.MAPS)
EXTRA_MP = tuple((k, v[0]) for k, v in maps.MAPS.items() if k not in CORE_MP)
CAMPAIGN_LEVELS = tuple((k, v[0]) for k, v in maps.LEVELS.items())


class SetupApp(tk.Tk):
    def __init__(self) -> None:
        super().__init__()
        self.title("Halo 3 for Minecraft — Setup & Asset Converter")
        self.geometry("820x720")
        self.minsize(740, 620)
        self.configure(bg="#11161d")

        self._style()
        self.log_queue: queue.Queue[str] = queue.Queue()
        self.worker_thread: threading.Thread | None = None
        self.voices: list[detect.VoiceBank] = []

        self.h3ek_var = tk.StringVar()
        self.mcc_var = tk.StringVar()
        self.voice_var = tk.StringVar()
        self.mods_var = tk.StringVar()
        self.layout_var = tk.StringVar(value="split_jars")
        self.workers_var = tk.IntVar(value=min(8, os.cpu_count() or 4))

        self.mp_vars: dict[str, tk.BooleanVar] = {k: tk.BooleanVar(value=True) for k, _ in EXTRA_MP}
        self.sp_vars: dict[str, tk.BooleanVar] = {k: tk.BooleanVar(value=False) for k, _ in CAMPAIGN_LEVELS}

        self._build_ui()
        self._autodetect()
        self.after(120, self._drain_logs)

    def _style(self) -> None:
        style = ttk.Style(self)
        style.theme_use("clam")
        style.configure("TFrame", background="#11161d")
        style.configure("TLabelframe", background="#171f29", foreground="#8fd3ff", bordercolor="#2b3b4e")
        style.configure("TLabelframe.Label", background="#171f29", foreground="#8fd3ff", font=("Segoe UI", 10, "bold"))
        style.configure("TLabel", background="#171f29", foreground="#dce6f2", font=("Segoe UI", 9))
        style.configure("Header.TLabel", background="#11161d", foreground="#e8f3ff", font=("Segoe UI", 15, "bold"))
        style.configure("Sub.TLabel", background="#11161d", foreground="#8ea3b8", font=("Segoe UI", 9))
        style.configure("TCheckbutton", background="#171f29", foreground="#dce6f2", font=("Segoe UI", 9))
        style.configure("TRadiobutton", background="#171f29", foreground="#dce6f2", font=("Segoe UI", 9))
        style.configure("Accent.TButton", background="#1d6fa5", foreground="#ffffff", font=("Segoe UI", 10, "bold"), padding=8)
        style.map("Accent.TButton", background=[("active", "#2686c6"), ("disabled", "#314252")])

    def _build_ui(self) -> None:
        root = ttk.Frame(self, padding=14)
        root.pack(fill=tk.BOTH, expand=True)

        ttk.Label(root, text="HALO 3 FOR MINECRAFT — SETUP", style="Header.TLabel").pack(anchor=tk.W)
        ttk.Label(
            root,
            text="Converts your own Steam Halo 3 Editing Kit + MCC files locally. Zero Halo files are ever downloaded or uploaded.",
            style="Sub.TLabel",
        ).pack(anchor=tk.W, pady=(0, 10))

        # Paths section
        paths = ttk.LabelFrame(root, text="1. Game & Minecraft Locations", padding=10)
        paths.pack(fill=tk.X, pady=(0, 8))
        paths.columnconfigure(1, weight=1)

        self._path_row(paths, 0, "Halo 3 Editing Kit (H3EK.7z or folder):", self.h3ek_var, self._browse_h3ek)
        self._path_row(paths, 1, "MCC Halo 3 Audio (fmod/pc):", self.mcc_var, self._browse_mcc)

        ttk.Label(paths, text="Voice Language:").grid(row=2, column=0, sticky=tk.W, pady=3)
        self.voice_combo = ttk.Combobox(paths, textvariable=self.voice_var, state="readonly", width=36)
        self.voice_combo.grid(row=2, column=1, sticky=tk.W, padx=6, pady=3)

        ttk.Label(paths, text="Output / Minecraft mods/ folder:").grid(row=3, column=0, sticky=tk.W, pady=3)
        self.mods_combo = ttk.Combobox(paths, textvariable=self.mods_var)
        self.mods_combo.grid(row=3, column=1, sticky=tk.EW, padx=6, pady=3)
        ttk.Button(paths, text="Browse...", command=self._browse_mods).grid(row=3, column=2, pady=3)

        # Pack selector
        packs = ttk.LabelFrame(root, text="2. Choose Content Packs (Re-runnable anytime)", padding=10)
        packs.pack(fill=tk.BOTH, expand=True, pady=(0, 8))

        ttk.Label(
            packs,
            text=f"Core Pack (always included): Weapons, enemies, vehicles, Scarab, HUD, Control Room & 4 starter MP maps ({', '.join(CORE_MP)}).",
        ).pack(anchor=tk.W, pady=(0, 6))

        cols = ttk.Frame(packs)
        cols.pack(fill=tk.BOTH, expand=True)
        cols.columnconfigure(0, weight=3)
        cols.columnconfigure(1, weight=2)

        # MP maps column
        mp_box = ttk.LabelFrame(cols, text="Extra Multiplayer Maps (20)", padding=6)
        mp_box.grid(row=0, column=0, sticky=tk.NSEW, padx=(0, 6))
        mp_btns = ttk.Frame(mp_box)
        mp_btns.pack(fill=tk.X, pady=(0, 4))
        ttk.Button(mp_btns, text="All", width=6, command=lambda: self._set_all(self.mp_vars, True)).pack(side=tk.LEFT, padx=(0, 4))
        ttk.Button(mp_btns, text="None", width=6, command=lambda: self._set_all(self.mp_vars, False)).pack(side=tk.LEFT)
        mp_grid = ttk.Frame(mp_box)
        mp_grid.pack(fill=tk.BOTH, expand=True)
        for idx, (key, title) in enumerate(EXTRA_MP):
            ttk.Checkbutton(mp_grid, text=title, variable=self.mp_vars[key]).grid(row=idx // 2, column=idx % 2, sticky=tk.W, padx=4, pady=1)

        # Campaign levels column
        sp_box = ttk.LabelFrame(cols, text="Campaign Levels (9)", padding=6)
        sp_box.grid(row=0, column=1, sticky=tk.NSEW)
        sp_btns = ttk.Frame(sp_box)
        sp_btns.pack(fill=tk.X, pady=(0, 4))
        ttk.Button(sp_btns, text="All", width=6, command=lambda: self._set_all(self.sp_vars, True)).pack(side=tk.LEFT, padx=(0, 4))
        ttk.Button(sp_btns, text="None", width=6, command=lambda: self._set_all(self.sp_vars, False)).pack(side=tk.LEFT)
        for key, title in CAMPAIGN_LEVELS:
            ttk.Checkbutton(sp_box, text=title, variable=self.sp_vars[key]).pack(anchor=tk.W, pady=1)

        # Output layout & workers
        opts = ttk.LabelFrame(root, text="3. Install Layout & Performance", padding=8)
        opts.pack(fill=tk.X, pady=(0, 8))
        ttk.Radiobutton(
            opts,
            text="Split Pack Jars in mods/ (fast to copy to a laptop, easy to toggle levels)",
            variable=self.layout_var,
            value="split_jars",
        ).pack(anchor=tk.W)
        ttk.Radiobutton(
            opts,
            text="Loose halo3mc/assets/ folder (keeps mods/ clean with only halo3mc.jar)",
            variable=self.layout_var,
            value="loose",
        ).pack(anchor=tk.W)
        wrow = ttk.Frame(opts)
        wrow.pack(fill=tk.X, pady=(4, 0))
        ttk.Label(wrow, text="Parallel CPU workers:").pack(side=tk.LEFT)
        ttk.Spinbox(wrow, from_=1, to=max(1, os.cpu_count() or 8), textvariable=self.workers_var, width=5).pack(side=tk.LEFT, padx=6)

        # Action bar & log
        bar = ttk.Frame(root)
        bar.pack(fill=tk.X, pady=(0, 6))
        self.run_btn = ttk.Button(bar, text="Convert & Install Selected Packs", style="Accent.TButton", command=self._start)
        self.run_btn.pack(side=tk.LEFT)
        self.progress = ttk.Progressbar(bar, mode="indeterminate")
        self.progress.pack(side=tk.LEFT, fill=tk.X, expand=True, padx=(12, 0))

        self.log_box = tk.Text(root, height=8, bg="#0b0f14", fg="#cfe3f5", font=("Consolas", 9), state=tk.DISABLED)
        self.log_box.pack(fill=tk.BOTH, expand=False)

    def _path_row(self, parent: ttk.Widget, row: int, label: str, var: tk.StringVar, cmd) -> None:
        ttk.Label(parent, text=label).grid(row=row, column=0, sticky=tk.W, pady=3)
        ttk.Entry(parent, textvariable=var).grid(row=row, column=1, sticky=tk.EW, padx=6, pady=3)
        ttk.Button(parent, text="Browse...", command=cmd).grid(row=row, column=2, pady=3)

    def _set_all(self, mapping: dict[str, tk.BooleanVar], state: bool) -> None:
        for var in mapping.values():
            var.set(state)

    def _autodetect(self) -> None:
        kit = detect.find_h3ek()
        if kit:
            self.h3ek_var.set(str(kit))
            self._log(f"Detected H3EK: {kit}")
        fmod = detect.find_mcc_fmod()
        if fmod:
            self.mcc_var.set(str(fmod))
            self._refresh_voices(fmod)
            self._log(f"Detected MCC Halo 3 audio: {fmod}")
        mods_dirs = detect.find_minecraft_mods()
        export_fallback = Path.home() / "Desktop" / "halo3mc-mods"
        choices = [str(p) for p in mods_dirs] + [str(export_fallback)]
        self.mods_combo["values"] = choices
        self.mods_var.set(choices[0])
        if mods_dirs:
            self._log(f"Detected {len(mods_dirs)} Minecraft mods folder(s); defaulted to {mods_dirs[0]}")
        else:
            self._log(f"No Minecraft mods/ folder detected yet; defaulted to export folder {export_fallback}")

    def _refresh_voices(self, fmod_dir: Path) -> None:
        self.voices = detect.list_voices(fmod_dir)
        labels = [f"{v.label} ({v.fsb.name})" for v in self.voices]
        self.voice_combo["values"] = labels
        if labels:
            self.voice_var.set(labels[0])

    def _browse_h3ek(self) -> None:
        chosen = filedialog.askopenfilename(title="Select H3EK.7z (or Cancel to pick an extracted folder)",
                                            filetypes=[("7z archive", "*.7z"), ("All files", "*.*")])
        if not chosen:
            chosen = filedialog.askdirectory(title="Select extracted H3EK folder (containing tags/)")
        if chosen:
            self.h3ek_var.set(chosen)

    def _browse_mcc(self) -> None:
        chosen = filedialog.askdirectory(title="Select MCC halo3/fmod/pc folder")
        if chosen:
            self.mcc_var.set(chosen)
            self._refresh_voices(Path(chosen))

    def _browse_mods(self) -> None:
        chosen = filedialog.askdirectory(title="Select Minecraft instance mods/ folder")
        if chosen:
            self.mods_var.set(chosen)

    def _log(self, text: str) -> None:
        self.log_queue.put(text)

    def _drain_logs(self) -> None:
        try:
            while True:
                line = self.log_queue.get_nowait()
                self.log_box.configure(state=tk.NORMAL)
                self.log_box.insert(tk.END, line + "\n")
                self.log_box.see(tk.END)
                self.log_box.configure(state=tk.DISABLED)
        except queue.Empty:
            pass
        self.after(120, self._drain_logs)

    def _start(self) -> None:
        kit = Path(self.h3ek_var.get().strip())
        mods_dir = Path(self.mods_var.get().strip())
        if not kit.exists():
            messagebox.showerror("Missing H3EK", "Please select your Steam H3EK.7z or extracted H3EK folder.")
            return
        if not str(mods_dir):
            messagebox.showerror("Missing mods folder", "Please select your Minecraft mods/ folder.")
            return
        fmod_dir = Path(self.mcc_var.get().strip()) if self.mcc_var.get().strip() else None
        voice_fsb: Path | None = None
        if self.voices and self.voice_combo.current() >= 0:
            voice_fsb = self.voices[self.voice_combo.current()].fsb
        sfx_fsb = detect.find_sfx(fmod_dir)

        selected_mp = list(CORE_MP) + [k for k, v in self.mp_vars.items() if v.get()]
        selected_sp = [k for k, v in self.sp_vars.items() if v.get()]
        layout = self.layout_var.get()
        workers = max(1, int(self.workers_var.get()))

        self.run_btn.configure(state=tk.DISABLED)
        self.progress.start(12)
        self.worker_thread = threading.Thread(
            target=self._run_conversion,
            args=(kit, voice_fsb, sfx_fsb, mods_dir, selected_mp, selected_sp, layout, workers),
            daemon=True,
        )
        self.worker_thread.start()

    def _run_conversion(self, kit: Path, voice_fsb: Path | None, sfx_fsb: Path | None, mods_dir: Path,
                        selected_mp: list[str], selected_sp: list[str], layout: str, workers: int) -> None:
        try:
            work_root = mods_dir.parent / "halo3mc" / "work"
            cache_dir = kit if kit.is_dir() else work_root / "h3ek-cache"
            out_halo = work_root / "converted" / "assets" / "halo3mc" / "halo"
            args = [
                "--kit", str(kit),
                "--cache", str(cache_dir),
                "--out", str(out_halo),
                "--maps", ",".join(selected_mp),
                "--levels", ",".join(selected_sp) if selected_sp else "none",
                "--workers", str(workers),
            ]
            if voice_fsb:
                args += ["--voices", str(voice_fsb)]
            if sfx_fsb:
                args += ["--sfx", str(sfx_fsb)]
            self._log(f"Starting conversion ({len(selected_mp)} MP maps, {len(selected_sp)} campaign levels, {workers} workers)...")
            rc = library.main(args)
            if rc != 0:
                self._log(f"Converter exited with code {rc}. Check logs above.")
                self.after(0, lambda: messagebox.showwarning("Conversion finished with warnings", f"Converter returned exit code {rc}."))
            if layout == "split_jars":
                packager.package_split_jars(out_halo, mods_dir, log=self._log)
            else:
                packager.install_loose_assets(out_halo, mods_dir, log=self._log)
            for cand in (
                Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parent)) / "halo3mc.jar",
                Path(sys.executable).resolve().parent / "halo3mc.jar",
                Path.cwd() / "halo3mc.jar",
                Path(__file__).resolve().parents[1] / "fabric" / "build" / "libs" / "halo3mc.jar",
            ):
                if cand.is_file():
                    packager.install_main_jar(cand, mods_dir, log=self._log)
                    break
            self._log(f"All done! Mod files are ready in: {mods_dir}")
            self.after(0, lambda: messagebox.showinfo(
                "Setup Complete",
                f"Halo 3 mod packs are ready in:\n{mods_dir}\n\n"
                "Make sure you launch Minecraft Java 26.4.1 with Fabric Loader (0.20.1+) and Fabric API installed.\n"
                "If you exported to a separate folder, copy all .jar files there into your launcher's mods/ folder.",
            ))
        except Exception as exc:  # noqa: BLE001
            self._log(f"ERROR: {exc}")
            self.after(0, lambda: messagebox.showerror("Setup Failed", str(exc)))
        finally:
            self.after(0, self._finish_ui)

    def _finish_ui(self) -> None:
        self.progress.stop()
        self.run_btn.configure(state=tk.NORMAL)


def main() -> int:
    app = SetupApp()
    app.mainloop()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
