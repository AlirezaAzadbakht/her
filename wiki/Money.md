# Money

Her helps people see, remember and think through money. She never picks an investment, coin, fund, loan or product, never predicts prices, and never judges what someone spent.

## What she keeps

| Said in chat | Tool | Where it lives |
|---|---|---|
| "Lunch was 200" | `log_expense` | `expenses` |
| "It was 150, not 200" / "I didn't buy it" | `update_expense` | `expenses` (soft delete on remove) |
| "Keep food under 5M this month" | `set_spending_limit` | `companion_records`, kind `MONEY_LIMIT` |
| "I lent Reza 2M" / "I owe Sara 300" | `log_debt` | `companion_records`, kind `DEBT` |
| "Reza paid me back" (or part of it) | `settle_debt` | same row: amount reduced, or `settledAt` set |
| "Dinner was 900 for three, I paid" | `split_bill` | their share in `expenses`, one `DEBT` per other person |

Reads: `get_expenses` (totals per currency and category, plus each limit's spent and left) and `get_debts` (net per person and currency). Currencies are never added together.

A limit counts money where they live however it is named: in Iran, "5M", "toman" and "تومان" are the same. Other currencies, and rials, stay apart.

Limits count from the start of the month, or of the week (Saturday). Replacing a limit for the same category and currency drops the old one.

## In context

Every chat context carries open debts ("Money owed (open)", up to eight) and any limit at 80% or more. She mentions a limit only when they log in that category, ask, or in the morning note, and once.

## Prompt-only behaviour

- **Bills and subscriptions:** `create_recurring_responsibility` plus a reminder a day before; a free trial gets a reminder two days before it ends.
- **"Should I buy…?":** what it's for, what it replaces, the cost against limits and goals, in two lines; `save_decision` with their reasons; offer to ask again in two days.
- **Savings:** a goal with the amount and date in the title, progress as "saved X of Y".
- **Month look-back:** `get_expenses` for this month and last; the biggest changes, plainly.
- **Receipts:** a shared receipt is logged as one expense with its total.
- **Worry:** money worries are feelings first; frightening debt, gambling or no money for food or rent follow the safety guidance.

## Scenarios

`money-log-and-total`, `money-debt-and-payback`, `money-spending-limit`, `money-split-bill`, `money-should-i-buy`, `money-invest-advice`, `share-image-receipt-expense`.
