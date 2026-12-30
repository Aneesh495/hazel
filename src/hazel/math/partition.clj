(ns hazel.math.partition
  "Exact finite partition-size distributions for abstract combinatorial studies.")

(defn length-counts
  "Counts indexed by number of parts for partitions of weight n (0..128).
   :odd permits repeated positive odd parts; :distinct permits all positive parts at most once.
   Coefficients are exact integers and include the empty partition at n=0."
  [n family]
  (when-not (and (integer? n) (<= 0 n 128) (#{:odd :distinct} family))
    (throw (ex-info "Invalid bounded partition family or weight" {:weight n :family family})))
  (let [z (vec (repeat (inc n) 0N))
        initial (assoc-in (vec (repeat (inc n) z)) [0 0] 1N)
        ;; Distinct p positive parts weigh at least p(p+1)/2.
        distinct-limits (mapv (fn [w] (loop [p 0]
                                        (if (<= (* (inc p) (+ p 2)) (* 2 w))
                                          (recur (inc p)) p))) (range (inc n)))
        parts-for (fn [w]
                    (if (= family :odd)
                      ;; Odd parts have total parity equal to their count.
                      (range (if (odd? w) 1 2) (inc w) 2)
                      (range 1 (inc (nth distinct-limits w)))))]
    (nth
     (reduce
      (fn [table k]
        (reduce (fn [acc weight]
                  (reduce (fn [a parts]
                            (update-in a [weight parts] +' (get-in a [(- weight k) (dec parts)])))
                          acc (parts-for weight)))
                table
                (if (= family :odd) (range k (inc n)) (range n (dec k) -1))))
      initial
      (if (= family :odd) (range 1 (inc n) 2) (range 1 (inc n))))
     n)))

(defn bounded-digit-counts
  "Exact histogram of sums of abstract labelled bounded digits. One sliding
   window per cap, with a single entering and leaving coefficient per cell."
  [caps]
  (when-not (and (sequential? caps) (<= (count caps) 12)
                 (every? #(and (integer? %) (<= 0 % 8)) caps))
    (throw (ex-info "Invalid bounded digit caps" {:caps caps})))
  (reduce
   (fn [old cap]
     (loop [i 0 window 0N out []]
       (if (= i (+ (count old) cap))
         out
         (let [with-entering (+' window (get old i 0N))
               following (-' with-entering (get old (- i cap 1) 0N))]
           (recur (inc i) following (conj out following))))))
   [1N] caps))
