"""Sounds of the kit: what the tags say about them, and the noise itself.

``sound`` tags say how a sound is chosen, how loud it is and how far it carries. The noise lies in
``fmod/pc/sfx.fsb``, an FSB5 bank of Vorbis packets, with ``sfx.fsb.info`` naming every piece by the file
it was made from: ``data\\<tag path>\\<permutation>.aif``. The packets are taken over as they are.

A bank leaves out Vorbis' set-up header and only gives its checksum. All of Halo 3's use two of them,
which come out of libvorbis itself for 48 kHz at its lower qualities; ``SETUPS`` holds them.

``<path>.hks``: ``HKS1``, the length of the text (u32), the text (JSON), then the packets, each behind
its length (u16). ``sound_looping`` tags become ``<path>.loop.json``.
"""
from __future__ import annotations

import base64
import json
import struct
import zlib
from dataclasses import dataclass
from pathlib import Path
from typing import Any

from converter.h3ek import files, space
from converter.h3ek.archive import H3EKArchive
from converter.h3ek.tagfile import Struct, TagFile

BANK, NAMES = "fmod/pc/sfx.fsb", "fmod/pc/sfx.fsb.info"
#: What the cutscenes would say if the game had been there, for ``installer/voices.py``: tags by their path.
UNSAID = "films/voices.json"
_RATES = {8: 44100, 9: 48000}
_CHANNELS = (1, 2, 6, 8)
_VORBIS, _SETUP_CHUNK, _LAYERS_CHUNK, _NAME_BYTES = 15, 11, 14, 280
#: Everything here comes along, whether or not something asks for it.
FOLDERS = ("weapons", "characters", "materials", "vehicles", "game_sfx", "visual_fx", "device_machines", "objects")

#: channels -> Vorbis set-up header
SETUPS = {
    1: zlib.decompress(base64.b85decode((
    'c-n<leNa<Z7QdiKs>r4+U~uVfVnGs&ETI7jOFIxjk^m|p5d!;`g%C;tQ6vei-O|Als8CE1LsnwULVzGo$Z7;y;|{ebsDSv9k`z;Fkuh<Mt(|^A'
    'NBYO!_t0JYSKr*+oOAD)-#zDd&O7({)f}iUkt+Vg-nq{Q03SdS3uwDK_;+|sVG1o{S4T-3uc=oZ%I2I>1n2g%oQ8^l3&UhJadYlonqLQB!<UAM'
    'TQP~4$&FM7B}JVQ6AQVYIZjl3m^u=!-l*qi(XMFu&1^zgZVPQ(%jdEEBb9+k?(kd<kDB_4L2+hSrxSnJuWaLaB1*H^99lyg&%ZZ!H=7f$bMR@e'
    'DENF?>O*)WdxWgs`2MX{A?D|$6yj#<daxG&VsjU%*;m~-;0xjaSlda}+^1?@WwnX9p|}a~1w;TYRRwd81z$fGk$H!nX-~@$*3Kpfg-a^Li48Kd'
    'Gz3FU;q-O%ZYGZfl#&P=MSg$`0N6zxBd&Q)4=ACsj%*!rzpK#Hm$AyD$KA@REwgU!{%E(`pqODrom5ODdJKx@>M}+-v@<Az>dR=WlJSZ=wF1SY'
    '307bI!CfS1ryp{s$`TxKEp*7tlEsWeY0CpQR~|Eq<9VJ<=%zkJ)ou*gwB#<>&)x*3H^Tb<p<pL^UbI`K2gaL9N@zUTN9O#i`!Ff}i1b>I|9to5'
    'i1L8y_5B&$-N*Qk$XdY!mv(A3asmJpbugbpX?Qjrp)`_8uF?7o@2`*U?=dyUP14U#$4z0A_w4zZq{p#Wh&uxYhk`P*hiCJ}gBLu8ioiPs(!pT|'
    'kJbybOvCxBgT4^LN?TKRt%8~j)swW-oxV7oby#WuNWQK}%TWG*Tva4zXw$fG3}sDyp0y`LINOdCIwbQ;^5RW3^UJDx%c@0ZL$OFF`PEnr9Y#_|'
    'WD`~c=_QG$8J^DLd)d#!#1eWbCw%;1L`HSQ^)@>9I5YEn@(p`(_K#^f!P#~}dY&?UekgrTo9$F)&nbnXVMH_{pL58Ibn<)4wJ!|SD|m<;03LEQ'
    'J)Gtqj%G2jEyAaZat44ftXQbc-HDn-PFn<5*TXeF5Shwk<~QF#Py6B~DR@1>hpN9%GvB9~?z2p<@=THflUZh=p0s*xmfspNc!9S9aO+t3^<&|%'
    'z`0QH!P$+&*sTh<+6s#vR{XOV_xuP6MQ;1Om;eA`BQEpl844y>E65xcWDg56Lxg*TzxBjt+nL#r*hu)+flDPvKYKu?L`FXNia16*Ze(nw4F8R?'
    '_E_6jjCCRP#yC?z^;hggV*MW>X)l8`82JSGDp7HbmC=7Zh~+u0)Nb~K_iFfW(#B7e+@Q99!5=uP(C{+`yR{|s?KN8d(f$eOtZz8{(bdrXwIBxo'
    'HG@Oz2`*`2^%-`y&^#v;jSP3VLc{WOD*4eKgK{_T3JI!x1_eJUs$H?07u5yp1Ng(=hOS$!AwDSvP?y@4yytsnj+VJ6I6YU1<S-HE_sO$AX5|WB'
    'zbz2v3gvSGp-7i}lli(`AiT*G&O#OT4qdu%R&H0RTuR}*PVQPp3PWphgz|X-;@Tl}E+KPEwIYW~{C%?Ur!2ebb-PkBtCAP05M((kSC{Q<m)KQu'
    'SGxpxOER|{Z&xCAp=3^p%+*NpK1M`KwRTm*y>>}ao<u~dL6#c|o$U{l$b6n8Z^u5kTj*?9aHxtqlJ^K9GIEoN<f)LNJjCgUw`(!vIRPT7fyhXn'
    'Lv@phA-fWgJROFdr&G-<5e)ffVcwET<ZNGX$QO1X&Sjx!sR8a{$QM)y=?&pewYfD73rfj7XTv?wek4(MTUA@!E?>x(h*<9}<m={_+a(YxUp`0L'
    'CkkyW`uWs@rP{@}RY=(WdC#=%Nx;=7Ju8#;S-H5Qc3xCg^p<9Ul=SI$i~Z=oPg=GG^wBqb`i*zu{K}}c#o}E-p&IQPJLet!;g`{~^zO$`$7EAu'
    'XYY<Mz8u|8|FkN6s=_<T@Q&t;sNOAld;R4flq%#<8FF<=rCiKNd~Xt_)(1=N?<Z5bDBFDN5`Dl&5lyC2k%=nOQJc*VZKiUYrAKP+ml~x7`Zx7v'
    'DQczZEp(|~T3{^G>-##)<$6nn-aOE3rcIe;lUAwT`q*ZbU$j)ZOj2B})SKxSt!G@8$B%41B6I&Cqf};uP`I(>%ps%f9b-9aq@t({MF&xoUI=&f'
    '5Btqg&2Ys$s7Irx%;;UK6dkEVQTavm@l&hZYlEK1QS<hbs0>54(p|PcL$5Goy{E&BpNnoQH1_E+WOtJpg40i$(Mg@B1BJ+snv4}Vvg|G@)nmxp'
    'Pnx5rEb^66@1%7<idI5oFXm+B)aa8*^jkbY+zsn?m-We%bzlV#5OV{KnX=0NaK3WIR<3{MRkX{xeZ>a7dNOG_a0VUlV(Pa~EmdAy?0>A4E9k&e'
    '+cuZ&fH%&yRGS7%FgITAg6|0|!6gY?y3Ldq3WbFU*|Q@OSc0&n7BjQw;9KO#o*j~lbn@a6$pSR~SW>v8a<;3AoVANi$-LWU{btHKxPqQ}I`Zwx'
    'Se4iE9lX#<Rj`%Eb_E1)wg!PCuq(6_w=f7t`7<p4uAE7hhg>?7N}#k)vj`Mz8(h<B<2+<-8=nBBf(;a{mS5oqKyV`LTVHh2&Lv{i;!`I8pnfqQ'
    '@@bOYwTih$$Z9`2@(oAlX);M+rV8PTxgWK7z53M^?<2?$zGAb*=uQ1_#b&j@q@b2<7p;%IP(Zzt7W&E<YO`#ElzPX`LSvW$*T{h{VgDX|vNCpT'
    '5VrAO#uxz^KH%$@0zryj!hoiV&kW5kzs3XPHJ~nb9i^VgUPn>4@_CeAZ4hkNU&Cwl@9Z!t)_aL-pyGp>5Gd*wr~iEyyac}Zs0y^c6U$&UG&ByZ'
    '1$@|j#qgVq;UTBBuqH^#AYL<UlMMgf9s$drq81cP4OR!T3AABBq1&K!!2UWh&7#r9_bFz&w4av@TyX3ELK~dbSKPRubI5MQd;Y43864MF%*1=X'
    'te%d?Po8*oybnm+7zjH3e-%~;s7u*JgC>DV>R|B<b|{B}scb?BroN&kMo)xeDy0<PC9<y>>I0KtV7F3nmD;Po;|$_Gk2vr}0=l$8n6#HojSL1L'
    'A1CbcBSKWV_%KcZy!yx=M4r~ZR@^GSCEnRu{drbBF?YApeB$`stnuK|z_h4SX^jPYNB%ht>x)c)_2#p79bx?_(YGW3q!72fmc}j)p~q6|*L`pZ'
    'd<R~pybL0?Qt!mXbWVXy%7f0s#P^A6a;X2_6yLzzpDZ-(NM2YM^)R?SiGbg@Yrxw8BvR{+9C1g}V`Af&35iL`_+?z@2i^cc^E>hu(}ndPZfFTO'
    'x=|DO5qSQP$z=SWh|B*4Wg{X`'))),
    2: zlib.decompress(base64.b85decode((
    'c-rk(Z%k8J7QZbpR4CfP2NtZR#UgzjB(z%%Wr=B@{ApjQ!lPBekWv0gL0sU$?6B@66^aX$?Lw(6bShg)TZSS=E07rz6GsIB9mPK&?nZ~z(7HOC'
    'nZ$|i$Gz{-$+};5KCB<-=DeHp&O7(qdw%Ei+|!6pe$!ZHAO+Z-{R{vYfLpFZa|ej~cxM7>ljIJRS@BMfDIQauC6S_0`6EZ|xvwVqCQf2e0U9wt'
    'SO`Nxc{jyzH0tE0*vyo(<(xz6ub293Pb;T*rWiYskKV8mW{j0k)P+vl2po${Zd#ui;1yYLk@8CiIX2nXSAKf5$%+Ss75SJ7ZMWi)o}#^&YG>aP'
    'fo>rQqDJ`wZi!9tO);$t-FoVrR~4K@e-tPHfMXuwnwh3k=a@hWK)6$6c_y-KlUvKx@w5tH0uBII>k)MiGIvp^xu2?ekX@+%Y;l)f|E9V05k-7i'
    'MI2>Sp&A+RB=WDZE4Zwf;t0S80OX3Ual(Fr2b78A9or`Yzb7qiRq|@_bfBp|X)&NaE)E17<Q;j+=j2RA&_S9Tt0dJ>&q2nvRiSI#;EjN?)<<zO'
    '@{zWNTrSkJPXv@TyOy9Ve!?rSNt=dT(rQ3mm$pdT3x+1&rV+A!FJ;;FCQx!5+XT7Y2_q*+EF<`?-Woj6UnO_fsfH20>Mz45xj7w%S$E`<;p@U`'
    'c4O3N-tce_@se-T&8X3{Yo4<J5SS1`C1?*#9fDKbvRQP*(HbQlb-T>c`P56drMIZ*)rCuUGQUf|!P&zepNQ3HCl?QvkAD?()ULl@Vi=!X!ch;5'
    'GD_oTglAzTRCFtI*Nl1{jq~UiP9_bfkqQj}S#xA|UekZ*CYhCI%T`00$iMY4e_xz_@l5HVrOGF7>W*ys<jLFSZ{IdQf7E`YxUcfRXw7x#iIIb`'
    ')*SJ0%Wq49&fWs-CpW2pUM=KJHwg0@g>%+ab+1fwDeIdDS=t}73lZ%DUCx1~oF@}Gk8RpVP1?sz`r^sb;;FjFOLZUj)qVT+vv;U@3+<u`fEOx@'
    'TV-~uEYCBnLdK9_41feGSw!aH49jzsRjBTBs|Qz$T~#&SqrdZg!K76bbUwi$vOhz;&rsJhxoaElsw{DNYtD;4_rJP){^ux-PVjC37J7JdJv^A;'
    'YRE8Xbfpx!_3WG7FzI2&hkV@kBLuYcUc|cr03cm>ok-0iWonyFGpW-~>NIisefpmpJGBpFS_o`1;6wn0{Mg07)6GZv8xhjbRb;6t=)vZTW5igL'
    'r1OgYwj@Pz^Nu9oUUf)J+zI=yM-b8qVfZNAxWEQ~cn+*p46A1i4q$W}jDZ$NYp;NBNOZPrg#_Niuy`5vAVs0Q;6^ESV~RQS`EbkDl}<=W?{Tjb'
    'W@xX~7UNN~G1wXU?4<TedQW@(GJYBVdl)H-girL)LU$ZP;Q+=x4XNt@;N85K3P3$?&JSy&KlN@H0Jr>E8~)$@V12u43<C<|x=QCl_Zgr-fKe%t'
    '#mxFE8Go*1$YPuZurK`6t%{ut>S#>rXq#op@sXlXNjY4AXy9?$yau}ngQW%;G7KKIFUaoxO55QI4s6f5`#OK47d88$;B_7W0FnW(|79n7F+%|>'
    '3&RNOV%zY+K5xrlu+wGmiDlosrfa-RA7>A=xI|`X*cYXJomGhBJkaU&?NC!>hMK;yYfw{0X)ZSZy~R~cYree9$)SWgJ!~2HA<_Bh?0Yh;USE2k'
    '@1)4?g==5UOVdM2#UJ#0eXvf?OBH(9WWZaB;q&><e{{>wuBZAAc(DLj#r?<r1}nsR9<0V)&fYHZ=?nKv(Hkfqm_`u<k?Tc@=F_(e+?>Q2p$Wl~'
    'lRY+kl<y`8G|r?W#L2@}q6V$x5GZ;k3PU|-bO0=$41-U5LG>&S_#1$cpN-CN$-Vd}QVyFGkIpO!I(iA|Oh0)?jV6@emIvLoE~<eb@ENL=Ks|In'
    '0WWeW+l!;gCTf}OK9p?)K(_+#^~1xnf$(k0_EYD=0l@%lOL;K_VDPBfUSY5YA(VFSb~OZgFvaYhd!4lp$+;)f_Xa~4iyy`1(8%fisb*KT9Rfqc'
    'cA&Ym-;2T!%%@d6rtq&!n5v_Y_Oo>dAc}n_$9%qHe}$>~LwF=`GB@wf%Rm#OQ>mQkh7BC2wVQ|%cn}OnO*VoB)0<llFaGo)Hj?O%1uB>)>>h&Z'
    'QSN6X(~XL!AwSfzyzeOjr0Fxji`~l?GOwxc9Xw2DrH+bdJGZR>uZ_dHAgG=tv55)|KEB!|j}&;8%5I${*%&%Ly<GGUhs{=U`r-(ZDMlyb4}E{d'
    'Z7r$YG4u396#8(fr0dGt{YCIK@x=G?saVZ9$(yGq{xmtgT=w0Sw_6WsCRYyvP}LR&vRh-uwmFbLM#NJPKuq{ug*ZybnF_lkz=O>-YshAm+;p^2'
    '&6ACg252tXMCC)<dYU6%I!H>-RDh#rNhlLQ4j-jt0uu-3i07dku7$7AeOd;mGggA;L>`+C28NP(peY<}=irn93M&F%M;U+|g3|^l{MKZuQMZjy'
    ')5~Dwc+@YPt4vAI#~&G9w`r>pwlPdl2$Qij7E|wFs?hD@r&RKk@ugU~n>U@9<hAwoVIK?-`S`jWO<igYIu)C#8ioHoSSYMet+3*3R2()sSE2>{'
    '8E9G{-6KTyf6Z)@R@e7Of(@JxV;PFF)}((vV_s(0D>wai3roOKvdS7jgm7iWw0ZE;>l=^Px9%+*4Ws*sgTNRGfQi}BQ5_Jcrlm_|yD~Dfb}Pc^'
    'f*1{U1JKRkC%Fd3E_``)c42wt#Si}iFh#>Tv;rfX&*#$|_0H%28>v|7Xa'))),
}


@dataclass(frozen=True)
class Piece:
    offset: int  # from the start of the bank
    size: int
    samples: int
    channels: int
    rate: int


class Bank:
    """The bank and its table of names."""

    def __init__(self, bank: Path, names: Path) -> None:
        self.file = bank
        self._fh = None
        with bank.open("rb") as f:
            magic, version, count, headers, texts, data, mode = struct.unpack("<4s6I", f.read(28))
            if magic != b"FSB5" or version != 1 or mode != _VORBIS:
                raise ValueError(f"{bank} is not a bank of Vorbis sounds")
            f.seek(60)
            table = f.read(headers)
        start = 60 + headers + texts
        raw, at = [], 0
        for _ in range(count):
            word, = struct.unpack_from("<Q", table, at)
            at += 8
            more, checksum, layers = word & 1, 0, 1
            while more:
                chunk, = struct.unpack_from("<I", table, at)
                at += 4
                size = chunk >> 1 & 0xFFFFFF
                if chunk >> 25 == _SETUP_CHUNK:
                    checksum, = struct.unpack_from("<I", table, at)
                elif chunk >> 25 == _LAYERS_CHUNK:
                    layers, = struct.unpack_from("<I", table, at)
                at += size
                more = chunk & 1
            raw.append(((word >> 7 & 0x7FFFFFF) * 32, word >> 34, _CHANNELS[word >> 5 & 3] * layers, _RATES.get(word >> 1 & 15, 0), checksum))
        known = {c: zlib.crc32(s) for c, s in SETUPS.items()}
        known[4] = known[6] = known[1]  # from all around: every channel for itself, like a single one
        text = names.read_bytes()
        self.pieces: dict[str, Piece] = {}
        for i, (offset, samples, channels, rate, checksum) in enumerate(raw):
            if known.get(channels) != checksum or not rate:
                continue
            end = raw[i + 1][0] if i + 1 < count else data
            name = text[i * _NAME_BYTES + 24:(i + 1) * _NAME_BYTES].split(b"\0")[0].decode("ascii", "replace")
            key = name.replace("\\", "/").removeprefix("data/").rsplit(".", 1)[0].lower()
            self.pieces[key] = Piece(start + offset, end - offset, samples, channels, rate)
        self.folders: dict[str, list[str]] = {}
        self.names: dict[str, list[str]] = {}
        for key in self.pieces:
            folder, _, name = key.rpartition("/")
            self.folders.setdefault(folder, []).append(key)
            self.names.setdefault(name, []).append(key)

    def find(self, path: str, group: str, name: str) -> Piece | None:
        for folder in (path.lower(), f"{path}/{group}".lower()):
            key = f"{folder}/{name}".lower()
            if key in self.pieces:
                return self.pieces[key]
            # Names in tags end after 31 letters, and a few files were renamed after the fact.
            near = [k for k in self.folders.get(folder, ()) if k.startswith(key)]
            if near:
                return self.pieces[near[0]]
        alone = self.folders.get(path.lower(), ())
        # A sound of one take may lie beside its folder instead of in it.
        if len(alone) == 1 or path.lower() in self.pieces:
            return self.pieces[alone[0] if len(alone) == 1 else path.lower()]
        # What the Chief and the Elites do in vehicles lies with the marines, who do it too.
        same = self.names.get(name.lower(), ())
        return self.pieces[same[0]] if len(same) == 1 else None

    def __enter__(self) -> Bank:
        if self._fh is None:
            self._fh = self.file.open("rb")
        return self

    def __exit__(self, *_exc) -> None:
        self.close()

    def close(self) -> None:
        if self._fh is not None:
            self._fh.close()
            self._fh = None

    def packets(self, pieces: list[Piece]) -> list[bytes]:
        out = []
        fh = self._fh
        owned = fh is None
        if owned:
            fh = self.file.open("rb")
        try:
            for p in pieces:
                fh.seek(p.offset)
                data = fh.read(p.size)
                at = 0
                while at + 2 <= len(data):  # the rest is padding
                    size, = struct.unpack_from("<H", data, at)
                    if size == 0 or at + 2 + size > len(data):
                        break
                    at += 2 + size
                out.append(data[:at])
        finally:
            if owned:
                fh.close()
        return out


def _some(row: dict[str, Any]) -> dict[str, Any]:
    return {k: v for k, v in row.items() if v not in (None, 0, 0.0, "", [], [0, 0], [0.0, 0.0], [0.0, 0.0, 0.0, 0.0])}


def classes(kit: H3EKArchive) -> dict[str, dict[str, Any]]:
    """What sounds of a kind have in common, by the kind's name."""
    root = TagFile(kit.read("tags/sound/sound_classes.sound_classes")).root
    names = TagFile(kit.read("tags/sound/weapons/assault_rifle/ar_fire.sound")).root.options("class")
    out = {}
    for name, row in zip(names, root["sound classes"]):
        near, far = row["distance bounds"]
        low, high = row["gain bounds"]
        out[name.replace(" ", "_")] = _some({
            "near": round(near * space.WU_TO_BLOCKS, 3), "far": round(far * space.WU_TO_BLOCKS, 3), "gain": round(high, 2),
            "quiet": round(low, 2), "per_tag": row["max sounds per tag [1,16]"], "per_object": row["max sounds per object [1,16]"],
            "priority": row["priority"], "doppler": round(row["doppler factor"], 2), "flat": row.option("stereo playback type") == "ambient"})
        # What of it goes into the room around the listener, what is left with water over his ears, and how far it steps
        # back for somebody who talks: zeros matter here.
        out[name.replace(" ", "_")] |= {"echo": round(row["air reverb gain"], 2), "under": round(row["underwater direct path gain"], 2),
                                        "under_echo": round(row["underwater reverb gain"], 2), "back": round(row["scripted dialog ducking"], 2)}
    return out


def music(kit: H3EKArchive) -> list[tuple[str, str]]:
    """Every piece of music the campaign plays, as its levels call for it."""
    return [("sound_looping", n[5:-14]) for n in sorted(kit.entries)
            if n.startswith("tags/levels/") and "/music/" in n and n.endswith(".sound_looping")]


def announcer(kit: H3EKArchive) -> set[str]:
    """Everything the man says who calls out a match: "Slayer", "Double Kill", "Flag taken"."""
    return {n[5:-6] for n in kit.entries if n.startswith("tags/sound/dialog/multiplayer_en/") and n.endswith(".sound")}


def convert(tag: bytes, path: str, bank: Bank) -> tuple[bytes | None, list[str]]:
    """One ``sound`` tag with its noise, and what is wrong with it; None when the bank has nothing of it."""
    root = TagFile(tag).root
    problems, pieces, groups = [], [], []
    offset = 0
    for group in root["pitch ranges"]:
        rows = []
        for p in group["permutations"]:
            piece = bank.find(path, group["name"].strip("|"), p["name"])
            if piece is None:
                problems.append(f"{p['name']} is not in the bank")
                continue
            pieces.append(piece)
            rows.append((p, piece))
        groups.append((group, rows))
    if not pieces:
        return None, problems
    noise = bank.packets(pieces)
    out, n = [], 0
    for group, rows in groups:
        sounds = []
        for p, piece in rows:
            sounds.append(_some({"at": offset, "size": len(noise[n]), "samples": piece.samples, "ch": piece.channels, "rate": piece.rate,
                                 "gain": round(p["gain"], 3), "skip": round(p["skip fraction"], 4)}) | {"at": offset})
            offset += len(noise[n])
            n += 1
        if sounds:
            out.append(_some({"pitch": group["natural pitch"], "bend": list(group["bend bounds"])}) | {"sounds": sounds})
    play, scale = root["playback"], root["scale"]
    far = [round(play[f"{k} distance"] * space.WU_TO_BLOCKS, 3) for k in ("don't play", "attack", "minimum", "maximum")]
    text = _some({
        "class": root.option("class").replace(" ", "_"), "gain": round(play["gain base"], 3), "vary": round(play["gain variance"], 3),
        "pitch": list(play["random pitch bounds"]), "skip": round(play["skip fraction"], 4), "far": far,
        "scale_gain": [round(x, 3) for x in scale["gain modifier"]], "scale_pitch": list(scale["pitch modifier"]),
        "scale_skip": [round(x, 4) for x in scale["skip fraction modifier"]]}) | {"groups": out}
    head = json.dumps(text, separators=(",", ":")).encode()
    return b"HKS1" + struct.pack("<I", len(head)) + head + b"".join(noise), problems


def loop(tag: bytes) -> tuple[dict[str, Any], set[str]]:
    """One ``sound_looping`` tag, and the sounds it is made of."""
    root = TagFile(tag).root
    needs: set[str] = set()

    def ref(row: Struct, name: str) -> str:
        path = row[name].path if row[name] is not None else ""
        if path:
            needs.add(path)
        return path

    tracks = [_some({"name": t["name"], "gain": round(t["gain"], 3), "fade_in": round(t["fade in duration"], 3),
                     "fade_out": round(t["fade out duration"], 3), "in": ref(t, "in"), "loop": ref(t, "loop"), "out": ref(t, "out"),
                     "alt_loop": ref(t, "alt loop"), "alt_out": ref(t, "alt out"), "rear": "rear" in (t.option("output effect") or "")})
              for t in root["tracks"]]
    details = [_some({"sound": ref(d, "sound"), "every": [round(x, 3) for x in d["random period bounds"]], "gain": round(d["detail gain"], 3),
                      "away": [round(x * space.WU_TO_BLOCKS, 3) for x in d["distance bounds"]], "yaw": [round(x, 4) for x in d["yaw bounds"]],
                      "tilt": [round(x, 4) for x in d["pitch bounds"]]}) for d in root["detail sounds"]]
    return _some({"tracks": tracks, "details": details}), needs


def kept(path: str) -> str:
    """The name a sound is kept under: the game reads no file with a space or an ampersand in its name."""
    return path.replace(" ", "_").replace("&", "_")


class Sounds:
    """Writes every sound asked for, and those of :data:`FOLDERS`."""

    def __init__(self, kit: H3EKArchive, out: Path, force: bool, voices: Path | None = None, sfx: Path | None = None,
                 step=lambda what, done, whole: None) -> None:
        self.kit, self.out, self.force, self.voices, self.sfx, self.step = kit, out, force, voices, sfx, step
        self.problems: list[str] = []
        self.unsaid: list[str] = []
        self.wanted: set[str] = set()
        self.loops: set[str] = set()
        for name in kit.entries:
            if name.startswith("tags/sound/") and name.split("/")[2] in FOLDERS:
                path, _, kind = name.removeprefix("tags/").rpartition(".")
                self.want(kind, path)

    def want(self, kind: str, path: str) -> None:
        if kind == "sound":
            self.wanted.add(path)
        elif kind == "sound_looping":
            self.loops.add(path)

    def speech(self, paths: set[str]) -> None:
        """What people say. The kit has no voices; the game itself does, in ``halo3/fmod/pc/english.fsb``."""
        folder = self.out / "sounds"
        if self.voices is None or not self.voices.exists():
            self.problems.append("no voices: --voices has to point at the game's own english.fsb")
            self.unsaid = [p for p in sorted(paths) if f"tags/{p}.sound" in self.kit.entries and not (folder / f"{kept(p)}.hks").exists()]
            return
        todo = [p for p in sorted(paths) if f"tags/{p}.sound" in self.kit.entries and (self.force or not (folder / f"{kept(p)}.hks").exists())]
        if not todo:
            return
        self._convert(todo, Bank(self.voices, self.voices.with_name(self.voices.name + ".info")))

    def leave(self) -> None:
        """Writes down what could not be said, so that it can be made up for where the game is."""
        target = self.out / UNSAID
        if self.unsaid:
            there = self.kit.extract([f"tags/{p}.sound" for p in self.unsaid])
            files.put(target, json.dumps({p: base64.b64encode(there[f"tags/{p}.sound"].read_bytes()).decode() for p in self.unsaid}))
        else:
            target.unlink(missing_ok=True)

    def _convert(self, todo: list[str], bank: Bank) -> None:
        there = self.kit.extract([f"tags/{p}.sound" for p in todo])
        with bank:
            for n, path in enumerate(todo):
                self.step("Sounds and voices", n, len(todo))
                data, problems = convert(there[f"tags/{path}.sound"].read_bytes(), path, bank)
                self.problems += [f"sound {path}: {p}" for p in problems]
                if data is None:
                    continue  # an empty file would keep the noise out for good
                target = self.out / "sounds" / f"{kept(path)}.hks"
                files.put(target, data)

    def write(self) -> None:
        folder = self.out / "sounds"
        folder.mkdir(parents=True, exist_ok=True)
        for channels, setup in SETUPS.items():
            files.put(folder / f"setup{channels}.bin", setup)
        files.put(folder / "classes.json", json.dumps(classes(self.kit), separators=(",", ":")))
        have = {n for n in self.loops if f"tags/{n}.sound_looping" in self.kit.entries}
        self.problems += [f"sound {p}.sound_looping is not in the kit" for p in sorted(self.loops - have)]
        there = self.kit.extract([f"tags/{p}.sound_looping" for p in sorted(have)])
        for path in sorted(have):
            text, needs = loop(there[f"tags/{path}.sound_looping"].read_bytes())
            self.wanted |= needs
            target = folder / f"{kept(path)}.loop.json"
            files.put(target, json.dumps(text, separators=(",", ":")))
        todo = []
        for path in sorted(self.wanted):
            if f"tags/{path}.sound" not in self.kit.entries:
                self.problems.append(f"sound {path} is not in the kit")
            elif self.force or not (folder / f"{kept(path)}.hks").exists():
                todo.append(path)
        if not todo:
            return
        sfx_info = self.sfx.with_name(self.sfx.name + ".info") if self.sfx is not None else None
        if self.sfx is not None and self.sfx.is_file() and sfx_info is not None and sfx_info.is_file():
            self._convert(todo, Bank(self.sfx, sfx_info))
        else:
            bank_files = self.kit.extract([BANK, NAMES])
            self._convert(todo, Bank(bank_files[BANK], bank_files[NAMES]))
