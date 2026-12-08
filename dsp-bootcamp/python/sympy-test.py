from sympy import symbols
from sympy.logic.boolalg import SOPform, POSform

a, b, c = symbols("a b c")
variables = [a, b, c]

ones = [ 1,4,5,6,7 ]
print("SOP:", SOPform(variables, ones))
print("POS:", POSform(variables, ones))
