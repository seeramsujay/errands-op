# The idea

A shopping list that plans the trip.

You keep one list, at home in Home Assistant or on your phone. When you head out,
the app works out which stores to visit and in what order, considering:

- what each store sells;
- when each store is open;
- which stores you usually buy things at;
- keeping cold things until last.

Once you're inside a store, it sorts your list in the order you usually walk the
aisles there.

## Principles

- **You stay in charge.** The app suggests; it never reorders, hides or deletes
  your list on its own. Route stops appear as small "Stop 2" badges, and your
  own order stays as you left it. Pinned items keep their place in the route.
- **Offline first.** Everything works without a connection. Home Assistant sync
  catches up when it can.
- **Your data stays yours.** No account, no analytics, no server of ours. A
  backup is a plain JSON file.

## How the learning works, in short

- **Store preference.** Every time you tick something off inside a store, that
  store gets a point for that kind of item. Over time, the route favours where you
  actually buy things.
- **Aisle order.** The order and timing of your ticks inside a store shows how its
  aisles are laid out. Ticks a few seconds apart say more than ticks 20 minutes
  apart. Over a few visits this settles into a walk order for that store.

The details, including the numbers, are in [ARCHITECTURE.md](ARCHITECTURE.md).
