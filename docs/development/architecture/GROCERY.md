# Grocery

How the grocery lists behave. The rules of this document have the prefix `GROCERY`.

- `GROCERY-1` **Grocery is a list app.** The rules of the list apps (`LIST-1` to `LIST-3`) are also the rules of the
  grocery lists.
- `GROCERY-2` **A bought item stays in the history.** A bought item is not on the list to buy any more, but in the
  history of the list. On request, a list also has the latest bought item of each name that is not on the list to buy.
  A deleted item is not in the history.
- `GROCERY-3` **A list learns from its items.** A list suggests the names of its earlier items, each name once, with
  the amount, the category and the photo of the latest item with this name. It does not suggest a name that is on the
  list to buy. Suggestions never come from another list. When a user removes a suggestion, the list forgets all bought
  items with this name.
- `GROCERY-4` **An item has at most one photo.** Each login that sees the list sees the photo. A new item gets the
  photo of the latest item with the same name on the same list.
- `GROCERY-5` **Each list has its own categories.** A category has a name that is unique on its list, an optional icon
  and a position. A new list starts with default categories. A list has its items in the order of the categories, and
  items without a category last.
- `GROCERY-6` **An item can have an amount.** An amount is a number with an optional unit, e.g. "500 g". An item
  without a number has no unit.
- `GROCERY-7` **The AI only proposes items.** A node sends a photo to the AI provider only when a user asks for the
  items in this photo. The answer has the items that the AI finds, but the node adds none of them to a list. A photo
  that does not belong to an item is deleted after one day.
