# Digits of pi, computed exactly with rational arithmetic.
# Machin's formula: pi = 16*atan(1/5) - 4*atan(1/239), with atan(x) as a
# truncated alternating series. Every intermediate value is an exact rational.

# atan(1/q) as sum of the first `terms` series terms: sum (-1)^k / ((2k+1) q^(2k+1))
fun atan_inv(q, k, terms) =
  if k >= terms then 0
  else (-1)^k / ((2*k + 1) * q^(2*k + 1)) + atan_inv(q, k + 1, terms)

# 12 terms of each series give far more than 10 correct digits.
let pi_approx = 16 * atan_inv(5, 0, 12) - 4 * atan_inv(239, 0, 12)

# First digits of pi as an integer: floor(pi * 10^10) = 31415926535
print floor(pi_approx * 10^10)

# And the exact rational approximation itself
print pi_approx
