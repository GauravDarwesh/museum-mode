"""What each painting is good for, how old pages are trimmed, and the TV's calendar of exhibitions and festivals.
Usage: python3 art/collection.py   -> checks everything and writes art/catalogue.json for the TV
"""
import json, os
HERE = os.path.dirname(os.path.abspath(__file__))

# name | times (m morning, d day, e evening, n night) | groups
# M Monet  W winter  S sea  P Paris and the Seine  V Venice and Italy  I India  K Krishna  A American  F flowers and tables
# G mist  H fields  B bold colour  R rain and storm
TAGS = """
01 en AS|01b md MP|01c d MS|02 d PB|02b md MS|03 md HF|03b md PH|03c d MVB|04 d ARH|04b d P|05 e AH|05b e MH|05c d SR
06 mn G|06b n FA|07 e AH|07b d B|07c de V|08 d B|08b m SP|10 m SGA|10b d MP|10c d MF|11 m SG|11b d MPF|12 d AB|12b m P|12c d MHF
13 d A|13b de MS|14 e AG|14b md PR|15 en A|15b m MG|15c d WAB|16 e SR A|16b m W P|17 en SG|17b d V|17c d SR|18 d P|18b e VB
20 d V|20b me S|20c me SGR|21 en AG|21b en FA|22 md WA|22b e AG|22c den F|23 e A|23b d BV|24 d A|24b n F|24c d PB|25 md HPF|25b d SR|26 e A
26b d B|27 en AR|27b m HPG|27c d H|28 m AF|29 m G|29b e VS|29c d V|30 md AS|30b e SA|31 d PB|31b d A|31c d PH|32 d B|32b e V|33 n A
33b me V|33c n FA|34 n SG|35 de PB|35b en S|35c me WA|36 d SA|36b m MGR|37 d H|37b de MF|38 de H|38b d P|38c me MG|39 d HR|39b e MW|40 en A
40b m MW|40c en RW|41 m SG|41b me AGS|42 d A|42b d B|42c d V|43 me SG|43b d S|44 de AH|44b me MWH|44c d MSR|45 en B|45b d H|46 m MWH|46b d P
46c de MVG|47 me PG|47b d MS|48 en H|48b me MSG
c154759 den IKR|c146117 de IK|c154754 en IK|c144854 dn I|c162328 md I|c314236 d IK|c154767 d I|c159533 e I|c170861 e I|c314477 en IK|c314113 md IK
c314218 d I|c314498 m IK|c677517 md I|c677522 n I|c154753 n IK|c170872 e I|c314442 d I|c314445 de I|c314451 n I|c146203 md IK|c153636 m IK
c155590 de IK|c156874 e I|c154758 m IK|c314487 de IK|c314439 dn IKR|c146192 n I|c162529 md I|c163103 md I|c147144 n IR|c170893 n IKR|c153992 n IKR
c162499 md I|c170869 n I|c314368 md I|rv1 en I|rv2 en I|rv3 md I|rv4 de I
c122351 en B|c144967 n SGA|c141639 e A|c150353 m V|c134072 d AH|c136911 e V|c140338 en PH|c109239 e WA|c164314 n G|c147017 d RH|c152765 d VS
c106088 m SRW|c93014 de AR|c126243 n SR|c115050 d SRA|c150968 n RA|c109249 e RVA|c149422 de HRA|c93015 d WA|c140428 n SG
"""

# left, top, right, bottom: the painted picture inside an old page's worn border
CROP = {
 "c154759": (.035,.05,.965,.95), "c146117": (.012,.015,.995,.985), "c154754": (.05,.065,.955,.93), "c144854": (.03,.048,.962,.94),
 "c162328": (.066,.092,.944,.903), "c314236": (.114,.152,.888,.83), "c154767": (.063,.082,.942,.922), "c159533": (.042,.058,.958,.94),
 "c170861": (.024,.042,.976,.958), "c314477": (.105,.132,.892,.863), "c314113": (.056,.077,.948,.918), "c314218": (.053,.082,.95,.915),
 "c314498": (.098,.145,.906,.873), "c677517": (.07,.112,.928,.888), "c677522": (.07,.118,.93,.888), "c154753": (.05,.062,.95,.933),
 "c170872": (.02,.028,.98,.895), "c314442": (.068,.13,.935,.915), "c314445": (.042,.058,.953,.937), "c314451": (.057,.064,.948,.928),
 "c146203": (.053,.062,.95,.938), "c153636": (.012,.017,.988,.973), "c155590": (.028,.017,.96,.985), "c156874": (.064,.062,.962,.943),
 "c154758": (.024,.042,.973,.948), "c314487": (.057,.082,.943,.928), "c314439": (.052,.072,.968,.918), "c146192": (.055,.06,.945,.93),
 "c162529": (.01,.0,.99,.92), "c163103": (.02,.01,.98,.945), "c147144": (.05,.04,.945,.965), "c170893": (.07,.085,.955,.89),
 "c153992": (.125,.085,.885,.915), "c162499": (.01,.05,.97,.95), "c170869": (.03,.022,.965,.975), "c314368": (.12,.085,.875,.915),
}

EXHIBITIONS = [("W", "Winter"), ("I", "Courts of India"), ("G", "Mist and Silence"), ("M", "Claude Monet"), ("A", "American Skies"), ("P", "Paris and the Seine"),
               ("F", "Flowers and Tables"), ("S", "By the Sea"), ("K", "The World of Krishna"), ("V", "Venice and Italy"), ("H", "Fields and Harvest"), ("B", "Bold Colour")]

FESTIVALS = {   # days before, days after, name shown, paintings
 "holi": (1, 1, "Holi", "c314236 c170869 c146117 rv3 c155590 c314487 c154754"),
 "ramnavami": (0, 1, "Ram Navami", "c314368 c677517 c677522 c162328"),
 "janmashtami": (0, 1, "Janmashtami", "c154759 c146117 c154754 c314477 c314498 c154753 c153636 c154758 c314487 c314439 c170893 c153992 c155590"),
 "ganesh": (0, 10, "Ganesh Chaturthi", "c162529 c163103"),
 "dussehra": (0, 0, "Dussehra", "c314368 c677517 c677522 c162328"),
 "diwali": (2, 3, "Diwali", "c146192 c162499 c155590 c314368 c314487 c163103 c170869 rv1 rv2 rv4 c122351"),
}
FIXED = [("01-26", "Republic Day", None), ("08-15", "Independence Day", None), ("12-24", "Christmas", "W"), ("12-25", "Christmas", "W")]

def tags():
    out = {}
    for part in TAGS.replace("\n", "|").split("|"):
        if part.strip():
            n, t, *g = part.split(); assert n not in out, n; assert set(t) <= set("mden"), part; out[n] = (t, "".join(g))
    return out

def main():
    import festivals, datetime as dt
    T = tags(); names = {l.split("\t")[0].strip() for l in open(os.path.join(HERE, "list.tsv"), encoding="utf-8")}
    print("not tagged:", sorted(names - set(T)), " not in list:", sorted(set(T) - names))
    group = lambda c: sorted(n for n in T if c in T[n][1])
    fest = []
    for y in range(2026, 2036):
        for k, d in festivals.year(y).items():
            b, a, label, w = FESTIVALS[k]; assert all(n in T for n in w.split()), k; d = dt.date.fromisoformat(d)
            fest.append({"from": str(d - dt.timedelta(b)), "to": str(d + dt.timedelta(a)), "name": label, "art": w.split()})
        for md, label, g in FIXED: fest.append({"from": f"{y}-{md}", "to": f"{y}-{md}", "name": label, "art": group(g or "I")})
    cat = {"paintings": {n: t for n, (t, _) in T.items()}, "rain": group("R"), "indian": sorted(set(group("I")) | set(group("K"))), "festivals": sorted(fest, key=lambda f: f["from"]),
           "exhibitions": [{"name": n, "art": group(c)} for c, n in EXHIBITIONS], "first_monday": "2026-12-21"}
    json.dump(cat, open(os.path.join(HERE, "catalogue.json"), "w", encoding="utf-8"), ensure_ascii=False)
    print({t: sum(t in v[0] for v in T.values()) for t in "mden"}, "rain", len(cat["rain"]))
    for c, n in EXHIBITIONS: print(f"{n:22}", len(group(c)), {t: sum(t in T[x][0] for x in group(c)) for t in "mden"})

if __name__ == "__main__": main()
