"""Works out Hindu festival dates from the sun and moon (needs `ephem`), for the TV's festival paintings.
Prints {year: {festival: "YYYY-MM-DD"}}. A day either way is normal between regional calendars, so the TV uses a window.
"""
import datetime as dt, json, math, sys
import ephem
IST = dt.timedelta(hours=5, minutes=30)

def lon(body, t):
    b = body(t); return math.degrees(ephem.Ecliptic(b, epoch=t).lon) % 360
def ayanamsa(t): return 23.853 + (ephem.Date(t) - ephem.Date("2000/1/1")) / 365.25 * 50.29 / 3600   # Lahiri
def tithi(d, hour):
    """0-29 at a given hour in India; 0-14 waxing, 15-29 waning."""
    t = ephem.Date(dt.datetime(d.year, d.month, d.day) + dt.timedelta(hours=hour) - IST)
    return int(((lon(ephem.Moon, t) - lon(ephem.Sun, t)) % 360) // 12)
def months(year):
    """new moon -> sidereal sign of the sun; a month with the same sign as the next one is the leap month."""
    t = ephem.Date(f"{year-1}/12/1"); out = []
    while True:
        t = ephem.next_new_moon(t); out.append((t, int(((lon(ephem.Sun, t) - ayanamsa(t)) % 360) // 30)))
        if t.datetime().year > year: return out
        t = ephem.Date(t + 1)
def day(year, sign, want, hour):
    m = months(year)
    for (a, s), (b, s2) in zip(m, m[1:]):
        if s == sign and s2 != s:      # the regular (not leap) month: the sun is in this sign when it begins
            d0 = (a.datetime() + IST).date()
            for k in range(10 if want >= 15 else 0, 32):
                d = d0 + dt.timedelta(k)
                if tithi(d, hour) == want and d.year == year: return d.isoformat()
            for k in range(10 if want >= 15 else 0, 32):     # the tithi missed that hour: take the day it is current at noon-ish
                d = d0 + dt.timedelta(k)
                if tithi(d, hour) == want + 1 and d.year == year: return d.isoformat()
def year(y):
    # sign: 11 Pisces=Chaitra, 3 Cancer=Shravana, 4 Leo=Bhadrapada, 5 Virgo=Ashwin, 10 Aquarius=Phalguna
    h = day(y, 10, 14, 18)             # the bonfire is the full-moon evening; colours the day after
    return {"holi": (dt.date.fromisoformat(h) + dt.timedelta(1)).isoformat(), "ramnavami": day(y, 11, 8, 12.5), "janmashtami": day(y, 3, 22, 24),
            "ganesh": day(y, 4, 3, 12.5), "dussehra": day(y, 5, 9, 14), "diwali": day(y, 5, 29, 18.5)}
if __name__ == "__main__":
    print(json.dumps({y: year(y) for y in range(int(sys.argv[1]), int(sys.argv[2]) + 1)}, indent=1))
