# Compound interest, computed exactly — no floating-point drift.

fun compound(principal, rate, years) = principal * (1 + rate) ^ years

# 1000 at 5% for 3 years: exactly 9261/8 (= 1157.625)
print compound(1000, 5/100, 3)

# The same thing via a pipeline
print 1000 |> \p -> compound(p, 5/100, 3)

# Monthly compounding: 1000 at nominal 6% compounded monthly for 2 years
print compound(1000, 6/100/12, 24)

# Present value of 1000 due in 10 years at 4%
print 1000 / (1 + 4/100) ^ 10

# Annuity: future value of 100 deposited yearly for n years at 5%
fun annuity(payment, rate, n) =
  if n <= 0 then 0
  else annuity(payment, rate, n - 1) * (1 + rate) + payment

print annuity(100, 5/100, 10)
